package org.tcc.api.application.sdui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.tcc.api.domain.auth.Household
import org.tcc.api.domain.exception.ConflictException
import org.tcc.api.domain.sdui.DashboardLayout
import org.tcc.api.domain.sdui.DashboardLayoutRepository
import java.util.UUID

class DashboardLayoutServiceTest {

    private val householdId = Household.DEFAULT_HOUSEHOLD_ID
    private lateinit var service: DashboardLayoutService

    @BeforeEach
    fun setUp() {
        service = DashboardLayoutService(InMemoryLayoutRepo())
    }

    @Test
    fun `creates updates versions and filters SDUI layouts by vertical`() {
        val created = service.createLayout(
            householdId,
            CreateDashboardLayoutRequest(
                slug = "hospital-ward-overview",
                title = "Hospital Ward Overview",
                vertical = "hospital-ward",
                clusterSlug = "floor-3",
                layoutJson = """{"gridColumns":12,"widgets":[{"id":"w1","type":"KPI_CARD"}]}"""
            )
        )
        assertEquals(1, created.version)

        service.createLayout(
            householdId,
            CreateDashboardLayoutRequest(
                slug = "factory-line-a",
                title = "Factory Line A",
                vertical = "factory-floor",
                layoutJson = """{"gridColumns":12,"widgets":[]}"""
            )
        )

        val updated = service.updateLayout(
            householdId,
            "hospital-ward-overview",
            UpdateDashboardLayoutRequest(title = "Floor 3 Ward Overview")
        )
        assertEquals(2, updated.version)
        assertEquals("Floor 3 Ward Overview", updated.title)

        val hospitalOnly = service.listLayouts(householdId, vertical = "hospital-ward")
        assertEquals(1, hospitalOnly.size)
        assertEquals("hospital-ward-overview", hospitalOnly.first().slug)
    }

    @Test
    fun `rejects duplicate slugs and invalid JSON`() {
        service.createLayout(
            householdId,
            CreateDashboardLayoutRequest(slug = "dup", title = "First", layoutJson = """{"widgets":[]}""")
        )
        assertThrows(ConflictException::class.java) {
            service.createLayout(
                householdId,
                CreateDashboardLayoutRequest(slug = "dup", title = "Second", layoutJson = """{"widgets":[]}""")
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            service.createLayout(
                householdId,
                CreateDashboardLayoutRequest(slug = "bad", title = "Bad", layoutJson = "not-json")
            )
        }
    }

    private class InMemoryLayoutRepo : DashboardLayoutRepository {
        private val store = LinkedHashMap<UUID, DashboardLayout>()
        override fun save(layout: DashboardLayout): DashboardLayout = layout.also { store[it.id] = it }
        override fun findByHouseholdIdAndSlug(householdId: UUID, slug: String): DashboardLayout? =
            store.values.firstOrNull { it.householdId == householdId && it.slug == slug }
        override fun findAllByHouseholdId(householdId: UUID, vertical: String?): List<DashboardLayout> =
            store.values.filter {
                it.householdId == householdId && (vertical == null || it.vertical == vertical.trim().lowercase())
            }
        override fun deleteById(id: UUID) {
            store.remove(id)
        }
    }
}
