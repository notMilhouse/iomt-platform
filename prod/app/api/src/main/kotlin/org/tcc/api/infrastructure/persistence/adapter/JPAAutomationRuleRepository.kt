package org.tcc.api.infrastructure.persistence.adapter

import org.springframework.stereotype.Component
import org.tcc.api.domain.automation.AutomationRule
import org.tcc.api.domain.automation.AutomationRuleRepository
import org.tcc.api.infrastructure.persistence.entity.AutomationRuleJPAEntity
import org.tcc.api.infrastructure.persistence.jpa.SpringDataAutomationRuleRepository
import java.util.UUID

@Component
class JPAAutomationRuleRepository(
    private val springDataRepository: SpringDataAutomationRuleRepository
) : AutomationRuleRepository {
    override fun save(rule: AutomationRule): AutomationRule =
        springDataRepository.save(AutomationRuleJPAEntity.fromDomain(rule)).toDomain()

    override fun findByIdAndHouseholdId(id: UUID, householdId: UUID): AutomationRule? =
        springDataRepository.findByIdAndHouseholdId(id, householdId)?.toDomain()

    override fun findAllByHouseholdId(householdId: UUID, metricType: String?): List<AutomationRule> =
        if (!metricType.isNullOrBlank()) {
            springDataRepository.findAllByHouseholdIdAndMetricTypeOrderByCreatedAtDesc(
                householdId,
                metricType.trim().uppercase()
            ).map { it.toDomain() }
        } else {
            springDataRepository.findAllByHouseholdIdOrderByCreatedAtDesc(householdId).map { it.toDomain() }
        }

    override fun deleteById(id: UUID) {
        springDataRepository.deleteById(id)
    }
}
