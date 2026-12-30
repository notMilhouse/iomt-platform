package org.tcc.api.application.governance

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.tcc.api.domain.auth.Household
import org.tcc.api.domain.governance.AuditEntry
import org.tcc.api.domain.governance.AuditEntryRepository
import java.time.Instant
import java.util.UUID

class AuditLogServiceTest {

    private val householdId = Household.DEFAULT_HOUSEHOLD_ID
    private lateinit var service: AuditLogService

    @BeforeEach
    fun setUp() {
        service = AuditLogService(InMemoryAuditRepo())
    }

    @Test
    fun `records and filters append-only audit entries`() {
        service.record(householdId, "admin@usp.br", "ADMIN", "CREATE", "CLUSTER", "floor-3", """{"nodeType":"FLOOR"}""")
        service.record(householdId, "admin@usp.br", "ADMIN", "UPDATE", "DEVICE", "esp32s3-scale-01")
        service.record(UUID.randomUUID(), "other@org.com", "ADMIN", "CREATE", "CLUSTER", "other-site")

        val all = service.query(householdId)
        assertEquals(2, all.size)

        val clusterCreates = service.query(householdId, action = "create", resourceType = "cluster")
        assertEquals(1, clusterCreates.size)
        assertEquals("CREATE", clusterCreates.first().action)
        assertEquals("floor-3", clusterCreates.first().resourceId)
    }

    private class InMemoryAuditRepo : AuditEntryRepository {
        private val store = mutableListOf<AuditEntry>()
        override fun save(entry: AuditEntry): AuditEntry = entry.also { store.add(it) }
        override fun findByHouseholdId(
            householdId: UUID,
            action: String?,
            resourceType: String?,
            from: Instant?,
            to: Instant?,
            limit: Int
        ): List<AuditEntry> = store
            .filter { e ->
                e.householdId == householdId &&
                    (action == null || e.action == action.trim().uppercase()) &&
                    (resourceType == null || e.resourceType == resourceType.trim().uppercase()) &&
                    (from == null || !e.createdAt.isBefore(from)) &&
                    (to == null || !e.createdAt.isAfter(to))
            }
            .sortedByDescending { it.createdAt }
            .take(limit)
    }
}
