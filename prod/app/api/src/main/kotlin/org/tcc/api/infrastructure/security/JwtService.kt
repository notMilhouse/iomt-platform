package org.tcc.api.infrastructure.security

import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.springframework.stereotype.Service
import org.tcc.api.domain.auth.AppUser
import org.tcc.api.domain.auth.UserRole
import org.tcc.api.infrastructure.config.AuthProperties
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import java.util.Date
import java.util.UUID
import javax.crypto.SecretKey

@Service
class JwtService(
    private val authProperties: AuthProperties
) {
    private val secureRandom = SecureRandom()

    private val signingKey: SecretKey by lazy {
        val rawBytes = authProperties.jwtSecret.toByteArray(StandardCharsets.UTF_8)
        val keyBytes = if (rawBytes.size >= 32) {
            rawBytes
        } else {
            MessageDigest.getInstance("SHA-256").digest(rawBytes)
        }
        Keys.hmacShaKeyFor(keyBytes)
    }

    fun generateAccessToken(user: AppUser, now: Instant = Instant.now()): String {
        val expiresAt = now.plusSeconds(authProperties.accessTokenTtlSeconds)
        return Jwts.builder()
            .subject(user.id.toString())
            .claim(CLAIM_EMAIL, user.email)
            .claim(CLAIM_ROLE, user.role.name)
            .claim(CLAIM_HOUSEHOLD_ID, user.householdId.toString())
            .issuedAt(Date.from(now))
            .expiration(Date.from(expiresAt))
            .signWith(signingKey, Jwts.SIG.HS256)
            .compact()
    }

    fun parseAccessToken(token: String): AuthenticatedUser? = runCatching {
        val claims = Jwts.parser()
            .verifyWith(signingKey)
            .build()
            .parseSignedClaims(token)
            .payload

        val userId = UUID.fromString(claims.subject)
        val email = claims.get(CLAIM_EMAIL, String::class.java)
            ?: return null
        val roleName = claims.get(CLAIM_ROLE, String::class.java)
            ?: return null
        val householdId = UUID.fromString(
            claims.get(CLAIM_HOUSEHOLD_ID, String::class.java) ?: return null
        )

        AuthenticatedUser(
            userId = userId,
            email = email,
            role = UserRole.valueOf(roleName),
            householdId = householdId
        )
    }.getOrNull()

    fun generateOpaqueRefreshToken(): String {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun sha256Hex(rawToken: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(rawToken.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString(separator = "") { "%02x".format(it) }
    }

    companion object {
        private const val CLAIM_EMAIL = "email"
        private const val CLAIM_ROLE = "role"
        private const val CLAIM_HOUSEHOLD_ID = "householdId"
    }
}
