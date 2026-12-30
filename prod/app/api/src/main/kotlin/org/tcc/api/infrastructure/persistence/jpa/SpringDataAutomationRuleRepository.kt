package org.tcc.api.infrastructure.persistence.jpa

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository
import org.tcc.api.infrastructure.persistence.entity.AutomationRuleJPAEntity
import java.util.UUID

@Repository
interface SpringDataAutomationRuleRepository : JpaRepository<AutomationRuleJPAEntity, UUID> {
    fun findByIdAndHouseholdId(id: UUID, householdId: UUID): AutomationRuleJPAEntity?
    fun findAllByHouseholdIdOrderByCreatedAtDesc(householdId: UUID): List<AutomationRuleJPAEntity>
    fun findAllByHouseholdIdAndMetricTypeOrderByCreatedAtDesc(
        householdId: UUID,
        metricType: String
    ): List<AutomationRuleJPAEntity>
}
