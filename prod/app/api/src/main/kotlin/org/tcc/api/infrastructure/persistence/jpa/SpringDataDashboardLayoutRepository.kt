package org.tcc.api.infrastructure.persistence.jpa

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository
import org.tcc.api.infrastructure.persistence.entity.DashboardLayoutJPAEntity
import java.util.UUID

@Repository
interface SpringDataDashboardLayoutRepository : JpaRepository<DashboardLayoutJPAEntity, UUID> {
    fun findByHouseholdIdAndSlug(householdId: UUID, slug: String): DashboardLayoutJPAEntity?
    fun findAllByHouseholdIdOrderByUpdatedAtDesc(householdId: UUID): List<DashboardLayoutJPAEntity>
    fun findAllByHouseholdIdAndVerticalOrderByUpdatedAtDesc(
        householdId: UUID,
        vertical: String
    ): List<DashboardLayoutJPAEntity>
}
