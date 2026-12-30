package org.tcc.api.infrastructure.persistence.adapter

import org.springframework.stereotype.Component
import org.tcc.api.domain.sdui.DashboardLayout
import org.tcc.api.domain.sdui.DashboardLayoutRepository
import org.tcc.api.infrastructure.persistence.entity.DashboardLayoutJPAEntity
import org.tcc.api.infrastructure.persistence.jpa.SpringDataDashboardLayoutRepository
import java.util.UUID

@Component
class JPADashboardLayoutRepository(
    private val springDataRepository: SpringDataDashboardLayoutRepository
) : DashboardLayoutRepository {
    override fun save(layout: DashboardLayout): DashboardLayout =
        springDataRepository.save(DashboardLayoutJPAEntity.fromDomain(layout)).toDomain()

    override fun findByHouseholdIdAndSlug(householdId: UUID, slug: String): DashboardLayout? =
        springDataRepository.findByHouseholdIdAndSlug(householdId, slug)?.toDomain()

    override fun findAllByHouseholdId(householdId: UUID, vertical: String?): List<DashboardLayout> =
        if (!vertical.isNullOrBlank()) {
            springDataRepository.findAllByHouseholdIdAndVerticalOrderByUpdatedAtDesc(
                householdId,
                vertical.trim().lowercase()
            ).map { it.toDomain() }
        } else {
            springDataRepository.findAllByHouseholdIdOrderByUpdatedAtDesc(householdId).map { it.toDomain() }
        }

    override fun deleteById(id: UUID) {
        springDataRepository.deleteById(id)
    }
}
