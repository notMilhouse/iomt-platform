package org.tcc.api.application.automation

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.tcc.api.domain.automation.AutomationRule
import org.tcc.api.domain.automation.AutomationRuleRepository
import org.tcc.api.domain.automation.RuleActionType
import org.tcc.api.domain.automation.RuleComparator
import org.tcc.api.domain.automation.RuleEvaluator
import org.tcc.api.domain.automation.TriggeredAction
import org.tcc.api.domain.exception.ResourceNotFoundException
import java.time.Instant
import java.util.UUID

data class CreateAutomationRuleRequest(
    @field:NotBlank @field:Size(max = 120) val name: String,
    @field:NotBlank @field:Size(max = 48) val metricType: String,
    val comparator: RuleComparator,
    val threshold: Double,
    val actionType: RuleActionType,
    @field:NotBlank @field:Size(max = 256) val actionTarget: String,
    val actionPayloadJson: String = "{}",
    val clusterSlug: String? = null,
    val cooldownSeconds: Int = 60,
    val enabled: Boolean = true
)

data class EvaluateRuleRequest(
    val clusterSlug: String? = null,
    @field:NotBlank val metricType: String,
    val value: Double
)

data class AutomationRuleResponse(
    val id: UUID,
    val clusterSlug: String?,
    val name: String,
    val metricType: String,
    val comparator: String,
    val threshold: Double,
    val actionType: String,
    val actionTarget: String,
    val actionPayloadJson: String,
    val cooldownSeconds: Int,
    val enabled: Boolean,
    val createdAt: Instant
) {
    companion object {
        fun from(rule: AutomationRule): AutomationRuleResponse = AutomationRuleResponse(
            id = rule.id,
            clusterSlug = rule.clusterSlug,
            name = rule.name,
            metricType = rule.metricType,
            comparator = rule.comparator.name,
            threshold = rule.threshold,
            actionType = rule.actionType.name,
            actionTarget = rule.actionTarget,
            actionPayloadJson = rule.actionPayloadJson,
            cooldownSeconds = rule.cooldownSeconds,
            enabled = rule.enabled,
            createdAt = rule.createdAt
        )
    }
}

@Service
class AutomationRuleService(
    private val repository: AutomationRuleRepository
) {
    @Transactional(readOnly = true)
    fun listRules(householdId: UUID, metricType: String? = null): List<AutomationRuleResponse> =
        repository.findAllByHouseholdId(householdId, metricType).map(AutomationRuleResponse::from)

    @Transactional
    fun createRule(householdId: UUID, request: CreateAutomationRuleRequest): AutomationRuleResponse {
        val rule = AutomationRule(
            id = UUID.randomUUID(),
            householdId = householdId,
            clusterSlug = request.clusterSlug?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
            name = request.name.trim(),
            metricType = request.metricType.trim().uppercase(),
            comparator = request.comparator,
            threshold = request.threshold,
            actionType = request.actionType,
            actionTarget = request.actionTarget.trim(),
            actionPayloadJson = request.actionPayloadJson.ifBlank { "{}" },
            cooldownSeconds = request.cooldownSeconds,
            enabled = request.enabled
        )
        return AutomationRuleResponse.from(repository.save(rule))
    }

    @Transactional
    fun deleteRule(householdId: UUID, id: UUID) {
        val existing = repository.findByIdAndHouseholdId(id, householdId)
            ?: throw ResourceNotFoundException("Automation rule not found with id: $id")
        repository.deleteById(existing.id)
    }

    @Transactional(readOnly = true)
    fun evaluate(householdId: UUID, request: EvaluateRuleRequest): List<TriggeredAction> {
        val rules = repository.findAllByHouseholdId(householdId, request.metricType)
        return RuleEvaluator.evaluate(
            rules = rules,
            clusterSlug = request.clusterSlug,
            metricType = request.metricType,
            value = request.value
        )
    }
}
