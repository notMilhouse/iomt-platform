package org.tcc.api.domain.auth

import java.time.Instant
import java.util.UUID

enum class UserRole {
    ADMIN,
    MEMBER
}

data class Household(
    val id: UUID,
    val name: String,
    val createdAt: Instant
) {
    init {
        require(name.isNotBlank()) { "Household name must not be blank." }
        require(name.length <= MAX_NAME_LENGTH) { "Household name must not exceed $MAX_NAME_LENGTH characters." }
    }

    fun rename(rawName: String): Household = copy(name = rawName.trim())

    companion object {
        const val MAX_NAME_LENGTH = 100
        val DEFAULT_HOUSEHOLD_ID: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")
        const val DEFAULT_HOUSEHOLD_NAME = "Default Household"

        fun create(name: String, now: Instant = Instant.now()): Household = Household(
            id = UUID.randomUUID(),
            name = name.trim(),
            createdAt = now
        )
    }
}

data class AppUser(
    val id: UUID,
    val householdId: UUID,
    val email: String,
    val passwordHash: String,
    val role: UserRole,
    val enabled: Boolean = true,
    val createdAt: Instant
) {
    init {
        require(email.isNotBlank()) { "Email must not be blank." }
        require(passwordHash.isNotBlank()) { "Password hash must not be blank." }
    }

    companion object {
        fun normalizeEmail(rawEmail: String): String = rawEmail.trim().lowercase()

        fun create(
            householdId: UUID,
            email: String,
            passwordHash: String,
            role: UserRole,
            now: Instant = Instant.now()
        ): AppUser = AppUser(
            id = UUID.randomUUID(),
            householdId = householdId,
            email = normalizeEmail(email),
            passwordHash = passwordHash,
            role = role,
            enabled = true,
            createdAt = now
        )
    }
}

data class RefreshToken(
    val id: UUID,
    val userId: UUID,
    val tokenHash: String,
    val expiresAt: Instant,
    val revoked: Boolean = false,
    val createdAt: Instant
) {
    fun isActive(now: Instant = Instant.now()): Boolean = !revoked && expiresAt.isAfter(now)

    fun revoke(): RefreshToken = copy(revoked = true)

    companion object {
        fun create(
            userId: UUID,
            tokenHash: String,
            expiresAt: Instant,
            now: Instant = Instant.now()
        ): RefreshToken = RefreshToken(
            id = UUID.randomUUID(),
            userId = userId,
            tokenHash = tokenHash,
            expiresAt = expiresAt,
            revoked = false,
            createdAt = now
        )
    }
}
