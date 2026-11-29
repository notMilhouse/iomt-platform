package org.tcc.api.infrastructure.persistence.jpa

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import org.tcc.api.infrastructure.persistence.entity.MeasurementJPAEntity
import java.util.UUID

@Repository
interface SpringDataMeasurementRepository :
    JpaRepository<MeasurementJPAEntity, UUID>,
    JpaSpecificationExecutor<MeasurementJPAEntity> {

    @Query(
        """
        SELECT m
        FROM MeasurementJPAEntity m
        JOIN ProfileJPAEntity p ON p.id = m.profileId
        WHERE m.id = :id AND p.householdId = :householdId
        """
    )
    fun findByIdAndHouseholdId(
        @Param("id") id: UUID,
        @Param("householdId") householdId: UUID
    ): MeasurementJPAEntity?

    @Query(
        """
        SELECT COUNT(m.id) > 0
        FROM MeasurementJPAEntity m
        JOIN ProfileJPAEntity p ON p.id = m.profileId
        WHERE m.id = :id AND p.householdId = :householdId
        """
    )
    fun existsByIdAndHouseholdId(
        @Param("id") id: UUID,
        @Param("householdId") householdId: UUID
    ): Boolean
}
