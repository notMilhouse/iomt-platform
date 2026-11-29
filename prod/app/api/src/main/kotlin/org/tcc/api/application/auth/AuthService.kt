package org.tcc.api.application.auth

import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.tcc.api.application.auth.dto.AuthResponse
import org.tcc.api.application.auth.dto.AuthSessionResult
import org.tcc.api.application.auth.dto.LoginRequest
import org.tcc.api.application.auth.dto.RegisterRequest
import org.tcc.api.application.auth.dto.UserInfoResponse
import org.tcc.api.domain.auth.AppUser
import org.tcc.api.domain.auth.Household
import org.tcc.api.domain.auth.HouseholdRepository
import org.tcc.api.domain.auth.RefreshToken
import org.tcc.api.domain.auth.RefreshTokenRepository
import org.tcc.api.domain.auth.UserRepository
import org.tcc.api.domain.auth.UserRole
import org.tcc.api.domain.exception.ConflictException
import org.tcc.api.domain.exception.ForbiddenException
import org.tcc.api.domain.exception.UnauthorizedException
import org.tcc.api.infrastructure.config.AuthProperties
import org.tcc.api.infrastructure.security.AuthenticatedUser
import org.tcc.api.infrastructure.security.JwtService
import java.time.Instant

@Service
class AuthService(
    private val householdRepository: HouseholdRepository,
    private val userRepository: UserRepository,
    private val refreshTokenRepository: RefreshTokenRepository,
    private val passwordEncoder: PasswordEncoder,
    private val jwtService: JwtService,
    private val authProperties: AuthProperties
) {

    @Transactional
    fun register(request: RegisterRequest, caller: AuthenticatedUser? = null): AuthSessionResult {
        val existingUsers = userRepository.count()
        if (!authProperties.openRegistration && existingUsers > 0 && caller?.role != UserRole.ADMIN) {
            throw ForbiddenException("Open registration is disabled. Contact an administrator.")
        }

        val normalizedEmail = AppUser.normalizeEmail(request.email)
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw ConflictException("An account with email '$normalizedEmail' already exists.")
        }

        val now = Instant.now()
        val requestedHouseholdName = request.householdName?.trim()?.takeIf { it.isNotEmpty() }

        val (household, role) = if (existingUsers == 0L) {
            val defaultHousehold = getOrCreateDefaultHousehold(now)
            val resolvedHousehold = if (requestedHouseholdName != null && requestedHouseholdName != defaultHousehold.name) {
                householdRepository.save(defaultHousehold.rename(requestedHouseholdName))
            } else {
                defaultHousehold
            }
            resolvedHousehold to UserRole.ADMIN
        } else if (requestedHouseholdName != null) {
            val created = householdRepository.save(Household.create(requestedHouseholdName, now))
            created to UserRole.ADMIN
        } else {
            getOrCreateDefaultHousehold(now) to UserRole.MEMBER
        }

        val passwordHash = passwordEncoder.encode(request.password)
        val user = userRepository.save(
            AppUser.create(
                householdId = household.id,
                email = normalizedEmail,
                passwordHash = passwordHash,
                role = role,
                now = now
            )
        )

        return issueSession(user, household, now)
    }

    @Transactional
    fun login(request: LoginRequest): AuthSessionResult {
        val normalizedEmail = AppUser.normalizeEmail(request.email)
        val user = userRepository.findByEmail(normalizedEmail)
            ?: throw UnauthorizedException("Invalid email or password.")

        if (!user.enabled || !passwordEncoder.matches(request.password, user.passwordHash)) {
            throw UnauthorizedException("Invalid email or password.")
        }

        val household = householdRepository.findById(user.householdId)
            ?: throw UnauthorizedException("Associated household is no longer available.")

        return issueSession(user, household, Instant.now())
    }

    @Transactional
    fun refresh(rawRefreshToken: String?): AuthSessionResult {
        if (rawRefreshToken.isNullOrBlank()) {
            throw UnauthorizedException("Refresh token cookie is missing.")
        }

        val now = Instant.now()
        val tokenHash = jwtService.sha256Hex(rawRefreshToken.trim())
        val existing = refreshTokenRepository.findByTokenHash(tokenHash)
            ?: throw UnauthorizedException("Invalid refresh token.")

        if (!existing.isActive(now)) {
            throw UnauthorizedException("Refresh token is expired or revoked.")
        }

        val user = userRepository.findById(existing.userId)
            ?: throw UnauthorizedException("Account associated with refresh token no longer exists.")

        if (!user.enabled) {
            throw UnauthorizedException("User account is disabled.")
        }

        val household = householdRepository.findById(user.householdId)
            ?: throw UnauthorizedException("Associated household is no longer available.")

        refreshTokenRepository.save(existing.revoke())
        return issueSession(user, household, now)
    }

    @Transactional
    fun logout(rawRefreshToken: String?) {
        if (rawRefreshToken.isNullOrBlank()) return
        val tokenHash = jwtService.sha256Hex(rawRefreshToken.trim())
        val existing = refreshTokenRepository.findByTokenHash(tokenHash) ?: return
        if (!existing.revoked) {
            refreshTokenRepository.save(existing.revoke())
        }
    }

    @Transactional(readOnly = true)
    fun currentUser(principal: AuthenticatedUser): UserInfoResponse {
        val user = userRepository.findById(principal.userId)
            ?: throw UnauthorizedException("Authenticated user no longer exists.")
        val household = householdRepository.findById(user.householdId)
            ?: throw UnauthorizedException("Associated household no longer exists.")
        return UserInfoResponse.from(user, household)
    }

    private fun issueSession(user: AppUser, household: Household, now: Instant): AuthSessionResult {
        val accessToken = jwtService.generateAccessToken(user, now)
        val rawRefreshToken = jwtService.generateOpaqueRefreshToken()
        val refreshToken = RefreshToken.create(
            userId = user.id,
            tokenHash = jwtService.sha256Hex(rawRefreshToken),
            expiresAt = now.plusSeconds(authProperties.refreshTokenTtlSeconds),
            now = now
        )
        refreshTokenRepository.save(refreshToken)

        val response = AuthResponse(
            accessToken = accessToken,
            expiresInSeconds = authProperties.accessTokenTtlSeconds,
            user = UserInfoResponse.from(user, household)
        )
        return AuthSessionResult(response = response, refreshToken = rawRefreshToken)
    }

    private fun getOrCreateDefaultHousehold(now: Instant): Household =
        householdRepository.findById(Household.DEFAULT_HOUSEHOLD_ID)
            ?: householdRepository.save(
                Household(
                    id = Household.DEFAULT_HOUSEHOLD_ID,
                    name = Household.DEFAULT_HOUSEHOLD_NAME,
                    createdAt = now
                )
            )
}
