package org.tcc.api.infrastructure.persistence.jpa

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import org.tcc.api.domain.profile.Profile
import org.tcc.api.domain.profile.ProfileSummary
import org.tcc.api.infrastructure.persistence.entity.ProfileJPAEntity
import java.time.Instant
import java.util.UUID

data class ProfileSummaryRow(
    val id: UUID,
    val householdId: UUID,
    val name: String,
    val createdAt: Instant,
    val updatedAt: Instant,
    val embeddingCount: Long,
    val measurementCount: Long
) {
    fun toDomain(): ProfileSummary = ProfileSummary(
        profile = Profile(
            id = id,
            name = name,
            createdAt = createdAt,
            updatedAt = updatedAt,
            householdId = householdId
        ),
        embeddingCount = embeddingCount,
        measurementCount = measurementCount
    )
}

@Repository
interface SpringDataProfileRepository : JpaRepository<ProfileJPAEntity, UUID> {

    fun findByIdAndHouseholdId(id: UUID, householdId: UUID): ProfileJPAEntity?

    fun existsByIdAndHouseholdId(id: UUID, householdId: UUID): Boolean

    @Query(
        """
        SELECT new org.tcc.api.infrastructure.persistence.jpa.ProfileSummaryRow(
            p.id,
            p.householdId,
            p.name,
            p.createdAt,
            p.updatedAt,
            (SELECT COUNT(pe.id) FROM EmbeddingJPAEntity pe WHERE pe.profileId = p.id),
            (SELECT COUNT(pm.id) FROM MeasurementJPAEntity pm WHERE pm.profileId = p.id)
        )
        FROM ProfileJPAEntity p
        ORDER BY p.createdAt ASC
        """
    )
    fun findAllSummaries(): List<ProfileSummaryRow>

    @Query(
        """
        SELECT new org.tcc.api.infrastructure.persistence.jpa.ProfileSummaryRow(
            p.id,
            p.householdId,
            p.name,
            p.createdAt,
            p.updatedAt,
            (SELECT COUNT(pe.id) FROM EmbeddingJPAEntity pe WHERE pe.profileId = p.id),
            (SELECT COUNT(pm.id) FROM MeasurementJPAEntity pm WHERE pm.profileId = p.id)
        )
        FROM ProfileJPAEntity p
        WHERE p.householdId = :householdId
        ORDER BY p.createdAt ASC
        """
    )
    fun findAllSummariesByHouseholdId(@Param("householdId") householdId: UUID): List<ProfileSummaryRow>

    @Query(
        """
        SELECT new org.tcc.api.infrastructure.persistence.jpa.ProfileSummaryRow(
            p.id,
            p.householdId,
            p.name,
            p.createdAt,
            p.updatedAt,
            (SELECT COUNT(pe.id) FROM EmbeddingJPAEntity pe WHERE pe.profileId = p.id),
            (SELECT COUNT(pm.id) FROM MeasurementJPAEntity pm WHERE pm.profileId = p.id)
        )
        FROM ProfileJPAEntity p
        WHERE p.id = :id
        """
    )
    fun findSummaryById(@Param("id") id: UUID): ProfileSummaryRow?

    @Query(
        """
        SELECT new org.tcc.api.infrastructure.persistence.jpa.ProfileSummaryRow(
            p.id,
            p.householdId,
            p.name,
            p.createdAt,
            p.updatedAt,
            (SELECT COUNT(pe.id) FROM EmbeddingJPAEntity pe WHERE pe.profileId = p.id),
            (SELECT COUNT(pm.id) FROM MeasurementJPAEntity pm WHERE pm.profileId = p.id)
        )
        FROM ProfileJPAEntity p
        WHERE p.id = :id AND p.householdId = :householdId
        """
    )
    fun findSummaryByIdAndHouseholdId(
        @Param("id") id: UUID,
        @Param("householdId") householdId: UUID
    ): ProfileSummaryRow?
}
