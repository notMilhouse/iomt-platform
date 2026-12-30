package org.tcc.api.domain.automation

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.tcc.api.domain.auth.Household
import java.time.Instant
import java.util.UUID

class RuleEvaluatorTest {

    private val householdId = Household.DEFAULT_HOUSEHOLD_ID

    @Test
    fun `triggers matching rule and respects cluster scope and cooldown`() {
        val now = Instant.parse("2026-12-30T16:00:00Z")
        val fanRule = AutomationRule(
            id = UUID.randomUUID(),
            householdId = householdId,
            clusterSlug = "barn-1",
            name = "Heat stress fan trigger",
            metricType = "TEMP_C",
            comparator = RuleComparator.GTE,
            threshold = 30.0,
            actionType = RuleActionType.MQTT_COMMAND,
            actionTarget = "iomt/v1/clusters/barn-1/modules/fan-01/cmd",
            actionPayloadJson = """{"command":"FAN_ON"}""",
            cooldownSeconds = 300
        )

        val triggered = RuleEvaluator.evaluate(listOf(fanRule), "barn-1", "TEMP_C", 32.5, now)
        assertEquals(1, triggered.size)
        assertEquals(RuleActionType.MQTT_COMMAND, triggered.first().actionType)

        // Wrong cluster should not trigger
        assertTrue(RuleEvaluator.evaluate(listOf(fanRule), "barn-2", "TEMP_C", 32.5, now).isEmpty())

        // Within cooldown should not trigger
        val withinCooldown = mapOf(fanRule.id to now.minusSeconds(60))
        assertTrue(RuleEvaluator.evaluate(listOf(fanRule), "barn-1", "TEMP_C", 32.5, now, withinCooldown).isEmpty())

        // After cooldown should trigger again
        val afterCooldown = mapOf(fanRule.id to now.minusSeconds(301))
        assertEquals(1, RuleEvaluator.evaluate(listOf(fanRule), "barn-1", "TEMP_C", 32.5, now, afterCooldown).size)
    }
}
