package org.tcc.api.application.metric

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.tcc.api.domain.auth.Household
import org.tcc.api.domain.device.Cluster
import org.tcc.api.domain.device.ClusterNodeType
import org.tcc.api.domain.device.ClusterRepository
import org.tcc.api.domain.exception.ResourceNotFoundException
import org.tcc.api.domain.metric.HealthMetric
import org.tcc.api.domain.metric.HealthMetricRepository
import org.tcc.api.domain.profile.Profile
import org.tcc.api.domain.profile.ProfileRepository
import org.tcc.api.domain.profile.ProfileSummary
import java.time.Instant
import java.util.UUID

class HealthMetricSubtreeTest {

    private val householdId = Household.DEFAULT_HOUSEHOLD_ID
    private lateinit var clusterRepo: InMemoryClusterRepo
    private lateinit var metricRepo: InMemoryMetricRepo
    private lateinit var service: HealthMetricService

    @BeforeEach
    fun setUp() {
        clusterRepo = InMemoryClusterRepo()
        metricRepo = InMemoryMetricRepo()
        service = HealthMetricService(metricRepo, EmptyProfileRepo(), clusterRepo)
    }

    @Test
    fun `lists and summarizes health metrics across a floor subtree`() {
        val floor = clusterRepo.save(
            Cluster.create(householdId, "floor-3", "Floor 3", nodeType = ClusterNodeType.FLOOR)
        )
        val room301 = clusterRepo.save(
            Cluster.create(householdId, "room-301", "Room 301", parentId = floor.id, nodeType = ClusterNodeType.ROOM, parentPath = floor.path)
        )
        val room302 = clusterRepo.save(
            Cluster.create(householdId, "room-302", "Room 302", parentId = floor.id, nodeType = ClusterNodeType.ROOM, parentPath = floor.path)
        )
        val otherFloor = clusterRepo.save(
            Cluster.create(householdId, "floor-4", "Floor 4", nodeType = ClusterNodeType.FLOOR)
        )

        val profileId = UUID.randomUUID()
        val t1 = Instant.parse("2026-12-30T01:00:00Z")
        val t2 = Instant.parse("2026-12-30T02:00:00Z")
        val t3 = Instant.parse("2026-12-30T03:00:00Z")

        metricRepo.save(HealthMetric.create(profileId, room301.id, "scale-301", "WEIGHT_KG", 70.0, "kg", measuredAt = t1))
        metricRepo.save(HealthMetric.create(profileId, room302.id, "scale-302", "WEIGHT_KG", 80.0, "kg", measuredAt = t2))
        metricRepo.save(HealthMetric.create(profileId, room301.id, "spo2-301", "SPO2_PCT", 98.0, "%", measuredAt = t3))
        metricRepo.save(HealthMetric.create(profileId, otherFloor.id, "scale-401", "WEIGHT_KG", 120.0, "kg", measuredAt = t3))

        val weightReadings = service.listByClusterSubtree(householdId, "floor-3", metricType = "WEIGHT_KG")
        assertEquals(2, weightReadings.size)

        val summary = service.summarizeByClusterSubtree(householdId, "floor-3")
        assertEquals("/floor-3", summary.path)
        assertEquals(3, summary.descendantClusterCount)
        assertEquals(3L, summary.totalReadings)
        assertEquals(2, summary.metrics.size)

        val spo2 = summary.metrics.first { it.metricType == "SPO2_PCT" }
        assertEquals(98.0, spo2.avg)
        assertEquals(1L, spo2.count)

        val weight = summary.metrics.first { it.metricType == "WEIGHT_KG" }
        assertEquals(75.0, weight.avg)
        assertEquals(70.0, weight.min)
        assertEquals(80.0, weight.max)
        assertEquals(t2, weight.latestAt)
    }

    @Test
    fun `throws not found for unknown cluster slug`() {
        assertThrows(ResourceNotFoundException::class.java) {
            service.summarizeByClusterSubtree(householdId, "does-not-exist")
        }
    }

    private class InMemoryClusterRepo : ClusterRepository {
        private val store = LinkedHashMap<UUID, Cluster>()
        override fun save(cluster: Cluster): Cluster = cluster.also { store[it.id] = it }
        override fun findById(id: UUID): Cluster? = store[id]
        override fun findByIdAndHouseholdId(id: UUID, householdId: UUID): Cluster? =
            store[id]?.takeIf { it.householdId == householdId }
        override fun findBySlug(slug: String): Cluster? = store.values.firstOrNull { it.slug == slug }
        override fun findAllByHouseholdId(householdId: UUID): List<Cluster> =
            store.values.filter { it.householdId == householdId }
        override fun findByHouseholdIdAndPathPrefix(householdId: UUID, pathPrefix: String): List<Cluster> =
            store.values
                .filter { it.householdId == householdId && (it.path == pathPrefix || it.path.startsWith("$pathPrefix/")) }
                .sortedBy { it.path }
    }

    private class InMemoryMetricRepo : HealthMetricRepository {
        private val store = LinkedHashMap<UUID, HealthMetric>()
        override fun save(metric: HealthMetric): HealthMetric = metric.also { store[it.id] = it }
        override fun saveAll(metrics: List<HealthMetric>): List<HealthMetric> = metrics.map(::save)
        override fun findById(id: UUID): HealthMetric? = store[id]
        override fun findByProfileId(profileId: UUID, metricType: String?, from: Instant?, to: Instant?): List<HealthMetric> =
            store.values.filter { it.profileId == profileId }
        override fun findByClusterIds(clusterIds: Collection<UUID>, metricType: String?, from: Instant?, to: Instant?): List<HealthMetric> =
            store.values.filter { m ->
                m.clusterId in clusterIds &&
                    (metricType == null || m.metricType == metricType.trim().uppercase()) &&
                    (from == null || !m.measuredAt.isBefore(from)) &&
                    (to == null || !m.measuredAt.isAfter(to))
            }.sortedByDescending { it.measuredAt }
        override fun deleteById(id: UUID) {
            store.remove(id)
        }
    }

    private class EmptyProfileRepo : ProfileRepository {
        override fun save(profile: Profile): Profile = error("unused")
        override fun findById(id: UUID): Profile? = null
        override fun findByIdAndHouseholdId(id: UUID, householdId: UUID): Profile? = null
        override fun findSummaryById(id: UUID): ProfileSummary? = null
        override fun findSummaryByIdAndHouseholdId(id: UUID, householdId: UUID): ProfileSummary? = null
        override fun findAllSummaries(): List<ProfileSummary> = emptyList()
        override fun findAllSummariesByHouseholdId(householdId: UUID): List<ProfileSummary> = emptyList()
        override fun existsById(id: UUID): Boolean = false
        override fun existsByIdAndHouseholdId(id: UUID, householdId: UUID): Boolean = false
        override fun deleteById(id: UUID) = Unit
    }
}
