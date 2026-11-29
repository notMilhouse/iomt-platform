package org.tcc.api.application.profile.dto

import org.tcc.api.domain.profile.Profile
import org.tcc.api.domain.profile.ProfileSummary
import java.time.Instant
import java.util.UUID

data class ProfileResponse(
    val id: UUID,
    val name: String,
    val embeddingCount: Long,
    val measurementCount: Long,
    val createdAt: Instant,
    val updatedAt: Instant
) {
    companion object {
        fun from(summary: ProfileSummary): ProfileResponse = ProfileResponse(
            id = summary.profile.id,
            name = summary.profile.name,
            embeddingCount = summary.embeddingCount,
            measurementCount = summary.measurementCount,
            createdAt = summary.profile.createdAt,
            updatedAt = summary.profile.updatedAt
        )

        fun fromNew(profile: Profile): ProfileResponse = ProfileResponse(
            id = profile.id,
            name = profile.name,
            embeddingCount = 0,
            measurementCount = 0,
            createdAt = profile.createdAt,
            updatedAt = profile.updatedAt
        )
    }
}
