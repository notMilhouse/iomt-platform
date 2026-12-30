package org.tcc.api.infrastructure.persistence.jpa

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import org.tcc.api.infrastructure.persistence.entity.ClusterJPAEntity
import org.tcc.api.infrastructure.persistence.entity.DeviceModuleJPAEntity
import java.util.UUID

@Repository
interface SpringDataClusterRepository : JpaRepository<ClusterJPAEntity, UUID> {
    fun findByIdAndHouseholdId(id: UUID, householdId: UUID): ClusterJPAEntity?
    fun findBySlug(slug: String): ClusterJPAEntity?
    fun findAllByHouseholdIdOrderByCreatedAtAsc(householdId: UUID): List<ClusterJPAEntity>

    @Query(
        """
        SELECT c
        FROM ClusterJPAEntity c
        WHERE c.householdId = :householdId
          AND (c.path = :exactPath OR c.path LIKE CONCAT(:exactPath, '/%'))
        ORDER BY c.path ASC
        """
    )
    fun findSubtreeByPath(
        @Param("householdId") householdId: UUID,
        @Param("exactPath") exactPath: String
    ): List<ClusterJPAEntity>
}

@Repository
interface SpringDataDeviceModuleRepository : JpaRepository<DeviceModuleJPAEntity, UUID> {
    fun findByDeviceId(deviceId: String): DeviceModuleJPAEntity?

    @Query(
        """
        SELECT d
        FROM DeviceModuleJPAEntity d
        JOIN ClusterJPAEntity c ON c.id = d.clusterId
        WHERE c.householdId = :householdId
        ORDER BY d.createdAt ASC
        """
    )
    fun findAllByHouseholdId(@Param("householdId") householdId: UUID): List<DeviceModuleJPAEntity>

    fun countByClusterId(clusterId: UUID): Long
}
