package org.tcc.api.infrastructure.persistence.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.tcc.api.domain.profile.Profile
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "profile")
class ProfileJPAEntity(
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    val id: UUID,

    @Column(name = "household_id", nullable = false)
    val householdId: UUID,

    @Column(name = "name", nullable = false, length = 100)
    var name: String,

    @Column(name = "created_at", nullable = false, updatable = false)
    val createdAt: Instant,

    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant
) {
    fun toDomain(): Profile = Profile(
        id = id,
        name = name,
        createdAt = createdAt,
        updatedAt = updatedAt,
        householdId = householdId
    )

    companion object {
        fun fromDomain(profile: Profile): ProfileJPAEntity = ProfileJPAEntity(
            id = profile.id,
            householdId = profile.householdId,
            name = profile.name,
            createdAt = profile.createdAt,
            updatedAt = profile.updatedAt
        )
    }
}
