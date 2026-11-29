package org.tcc.api.infrastructure.persistence.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.tcc.api.domain.auth.AppUser
import org.tcc.api.domain.auth.Household
import org.tcc.api.domain.auth.RefreshToken
import org.tcc.api.domain.auth.UserRole
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "household")
class HouseholdJPAEntity(
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    val id: UUID,

    @Column(name = "name", nullable = false, length = 100)
    var name: String,

    @Column(name = "created_at", nullable = false, updatable = false)
    val createdAt: Instant
) {
    fun toDomain(): Household = Household(id = id, name = name, createdAt = createdAt)

    companion object {
        fun fromDomain(household: Household): HouseholdJPAEntity = HouseholdJPAEntity(
            id = household.id,
            name = household.name,
            createdAt = household.createdAt
        )
    }
}

@Entity
@Table(name = "app_user")
class AppUserJPAEntity(
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    val id: UUID,

    @Column(name = "household_id", nullable = false)
    val householdId: UUID,

    @Column(name = "email", nullable = false, unique = true, length = 255)
    val email: String,

    @Column(name = "password_hash", nullable = false, length = 255)
    var passwordHash: String,

    @Column(name = "role", nullable = false, length = 20)
    var role: String,

    @Column(name = "enabled", nullable = false)
    var enabled: Boolean,

    @Column(name = "created_at", nullable = false, updatable = false)
    val createdAt: Instant
) {
    fun toDomain(): AppUser = AppUser(
        id = id,
        householdId = householdId,
        email = email,
        passwordHash = passwordHash,
        role = UserRole.valueOf(role),
        enabled = enabled,
        createdAt = createdAt
    )

    companion object {
        fun fromDomain(user: AppUser): AppUserJPAEntity = AppUserJPAEntity(
            id = user.id,
            householdId = user.householdId,
            email = user.email,
            passwordHash = user.passwordHash,
            role = user.role.name,
            enabled = user.enabled,
            createdAt = user.createdAt
        )
    }
}

@Entity
@Table(name = "refresh_token")
class RefreshTokenJPAEntity(
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    val id: UUID,

    @Column(name = "user_id", nullable = false)
    val userId: UUID,

    @Column(name = "token_hash", nullable = false, unique = true, length = 128)
    val tokenHash: String,

    @Column(name = "expires_at", nullable = false)
    val expiresAt: Instant,

    @Column(name = "revoked", nullable = false)
    var revoked: Boolean,

    @Column(name = "created_at", nullable = false, updatable = false)
    val createdAt: Instant
) {
    fun toDomain(): RefreshToken = RefreshToken(
        id = id,
        userId = userId,
        tokenHash = tokenHash,
        expiresAt = expiresAt,
        revoked = revoked,
        createdAt = createdAt
    )

    companion object {
        fun fromDomain(token: RefreshToken): RefreshTokenJPAEntity = RefreshTokenJPAEntity(
            id = token.id,
            userId = token.userId,
            tokenHash = token.tokenHash,
            expiresAt = token.expiresAt,
            revoked = token.revoked,
            createdAt = token.createdAt
        )
    }
}
