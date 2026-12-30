package org.tcc.api.application.automation

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.tcc.api.domain.auth.Household
import org.tcc.api.domain.automation.AutomationRule
import org.tcc.api.domain.automation.AutomationRuleRepository
import org.tcc.api.domain.automation.RuleActionType
import org.tcc.api.domain.automation.RuleComparator
import org.tcc.api.domain.exception.ResourceNotFoundException
import java.util.UUID

class AutomationRuleServiceTest {

    private val householdId = Household.DEFAULT_HOUSEHOLD_ID
    private lateinit var service: AutomationRuleService

    @BeforeEach
    fun setUp() {
        service = AutomationRuleService(InMemoryRuleRepo())
    }

    @Test
    fun `creates lists evaluates and deletes automation rules`() {
        val created = service.createRule(
            householdId,
            CreateAutomationRuleRequest(
                name = "Overheat Alert",
                metricType = "temp_c",
                comparator = RuleComparator.GTE,
                threshold = 80.0,
                actionType = RuleActionType.ALERT,
                actionTarget = "ops-channel",
                clusterSlug = "line-1"
            )
        )
        assertEquals("TEMP_C", created.metricType)
        assertEquals(1, service.listRules(householdId).size)

        val triggered = service.evaluate(
            householdId,
            EvaluateRuleRequest(clusterSlug = "line-1", metricType = "TEMP_C", value = 85.0)
        )
        assertEquals(1, triggered.size)
        assertEquals("Overheat Alert", triggered.first().ruleName)

        service.deleteRule(householdId, created.id)
        assertEquals(0, service.listRules(householdId).size)
        assertThrows(ResourceNotFoundException::class.java) {
            service.deleteRule(householdId, created.id)
        }
    }

    private class InMemoryRuleRepo : AutomationRuleRepository {
        private val store = LinkedHashMap<UUID, AutomationRule>()
        override fun save(rule: AutomationRule): AutomationRule = rule.also { store[it.id] = it }
        override fun findByIdAndHouseholdId(id: UUID, householdId: UUID): AutomationRule? =
            store[id]?.takeIf { it.householdId == householdId }
        override fun findAllByHouseholdId(householdId: UUID, metricType: String?): List<AutomationRule> =
            store.values.filter {
                it.householdId == householdId && (metricType == null || it.metricType == metricType.trim().uppercase())
            }
        override fun deleteById(id: UUID) {
            store.remove(id)
        }
    }
}
