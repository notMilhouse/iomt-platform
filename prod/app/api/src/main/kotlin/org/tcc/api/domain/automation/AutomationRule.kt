package org.tcc.api.domain.automation

import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.math.abs

enum class RuleComparator {
    GT, GTE, LT, LTE, EQ;

    fun matches(value: Double, threshold: Double): Boolean = when (this) {
        GT -> value > threshold
        GTE -> value >= threshold
        LT -> value < threshold
        LTE -> value <= threshold
        EQ -> abs(value - threshold) < 1e-6
    }
}

enum class RuleActionType {
    ALERT,
    MQTT_COMMAND,
    WEBHOOK
}

data class AutomationRule(
    val id: UUID,
    val householdId: UUID,
    val clusterSlug: String?,
    val name: String,
    val metricType: String,
    val comparator: RuleComparator,
    val threshold: Double,
    val actionType: RuleActionType,
    val actionTarget: String,
    val actionPayloadJson: String = "{}",
    val cooldownSeconds: Int = 60,
    val enabled: Boolean = true,
    val createdAt: Instant = Instant.now()
) {
    init {
        require(name.isNotBlank() && name.length <= 120) { "Rule name must be 1..120 characters." }
        require(metricType.isNotBlank() && metricType.length <= 48) { "metricType must be 1..48 characters." }
        require(threshold.isFinite()) { "threshold must be finite." }
        require(actionTarget.isNotBlank()) { "actionTarget must not be blank." }
        require(cooldownSeconds >= 0) { "cooldownSeconds must be >= 0." }
    }
}

data class TriggeredAction(
    val ruleId: UUID,
    val ruleName: String,
    val actionType: RuleActionType,
    val actionTarget: String,
    val actionPayloadJson: String,
    val metricType: String,
    val observedValue: Double,
    val threshold: Double
)

object RuleEvaluator {
    fun evaluate(
        rules: List<AutomationRule>,
        clusterSlug: String?,
        metricType: String,
        value: Double,
        now: Instant = Instant.now(),
        lastTriggeredByRuleId: Map<UUID, Instant> = emptyMap()
    ): List<TriggeredAction> {
        val normalizedMetric = metricType.trim().uppercase()
        val normalizedCluster = clusterSlug?.trim()?.lowercase()

        return rules.mapNotNull { rule ->
            if (!rule.enabled) return@mapNotNull null
            if (rule.metricType.uppercase() != normalizedMetric) return@mapNotNull null
            if (rule.clusterSlug != null && rule.clusterSlug.lowercase() != normalizedCluster) return@mapNotNull null
            if (!rule.comparator.matches(value, rule.threshold)) return@mapNotNull null

            val lastTriggered = lastTriggeredByRuleId[rule.id]
            if (lastTriggered != null && Duration.between(lastTriggered, now).seconds < rule.cooldownSeconds) {
                return@mapNotNull null
            }

            TriggeredAction(
                ruleId = rule.id,
                ruleName = rule.name,
                actionType = rule.actionType,
                actionTarget = rule.actionTarget,
                actionPayloadJson = rule.actionPayloadJson,
                metricType = normalizedMetric,
                observedValue = value,
                threshold = rule.threshold
            )
        }
    }
}

interface AutomationRuleRepository {
    fun save(rule: AutomationRule): AutomationRule
    fun findByIdAndHouseholdId(id: UUID, householdId: UUID): AutomationRule?
    fun findAllByHouseholdId(householdId: UUID, metricType: String? = null): List<AutomationRule>
    fun deleteById(id: UUID)
}
