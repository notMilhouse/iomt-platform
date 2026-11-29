package org.tcc.api.infrastructure.persistence.jpa

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import org.tcc.api.infrastructure.persistence.entity.HealthMetricJPAEntity
import org.tcc.api.infrastructure.persistence.entity.UnassignedMeasurementJPAEntity
import java.time.Instant
import java.util.UUID

@Repository
interface SpringDataUnassignedMeasurementRepository : JpaRepository<UnassignedMeasurementJPAEntity, UUID> {
    fun findByIdAndHouseholdId(id: UUID, householdId: UUID): UnassignedMeasurementJPAEntity?
    fun findAllByHouseholdIdOrderByMeasuredAtDesc(householdId: UUID): List<UnassignedMeasurementJPAEntity>

    @Modifying
    @Query("DELETE FROM UnassignedMeasurementJPAEntity u WHERE u.expiresAt < :now")
    fun deleteExpired(@Param("now") now: Instant): Int
}

@Repository
interface SpringDataHealthMetricRepository :
    JpaRepository<HealthMetricJPAEntity, UUID>,
    JpaSpecificationExecutor<HealthMetricJPAEntity>
