package org.tcc.api.infrastructure.persistence.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.tcc.api.domain.automation.AutomationRule
import org.tcc.api.domain.automation.RuleActionType
import org.tcc.api.domain.automation.RuleComparator
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "automation_rule")
class AutomationRuleJPAEntity(
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    val id: UUID,

    @Column(name = "household_id", nullable = false)
    val householdId: UUID,

    @Column(name = "cluster_slug", length = 64)
    var clusterSlug: String?,

    @Column(name = "name", nullable = false, length = 120)
    var name: String,

    @Column(name = "metric_type", nullable = false, length = 48)
    var metricType: String,

    @Column(name = "comparator", nullable = false, length = 8)
    var comparator: String,

    @Column(name = "threshold", nullable = false)
    var threshold: Double,

    @Column(name = "action_type", nullable = false, length = 32)
    var actionType: String,

    @Column(name = "action_target", nullable = false, length = 256)
    var actionTarget: String,

    @Column(name = "action_payload_json", nullable = false, columnDefinition = "text")
    var actionPayloadJson: String,

    @Column(name = "cooldown_seconds", nullable = false)
    var cooldownSeconds: Int,

    @Column(name = "enabled", nullable = false)
    var enabled: Boolean,

    @Column(name = "created_at", nullable = false, updatable = false)
    val createdAt: Instant
) {
    fun toDomain(): AutomationRule = AutomationRule(
        id = id,
        householdId = householdId,
        clusterSlug = clusterSlug,
        name = name,
        metricType = metricType,
        comparator = RuleComparator.valueOf(comparator),
        threshold = threshold,
        actionType = RuleActionType.valueOf(actionType),
        actionTarget = actionTarget,
        actionPayloadJson = actionPayloadJson,
        cooldownSeconds = cooldownSeconds,
        enabled = enabled,
        createdAt = createdAt
    )

    companion object {
        fun fromDomain(rule: AutomationRule): AutomationRuleJPAEntity = AutomationRuleJPAEntity(
            id = rule.id,
            householdId = rule.householdId,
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
