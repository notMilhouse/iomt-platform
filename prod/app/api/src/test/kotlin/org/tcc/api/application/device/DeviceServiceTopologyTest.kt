package org.tcc.api.application.device

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.tcc.api.application.device.dto.CreateClusterRequest
import org.tcc.api.application.device.dto.DeviceStatusPayload
import org.tcc.api.application.device.dto.UpdateClusterRequest
import org.tcc.api.domain.auth.Household
import org.tcc.api.domain.device.Cluster
import org.tcc.api.domain.device.ClusterRepository
import org.tcc.api.domain.device.DeviceModule
import org.tcc.api.domain.device.DeviceModuleRepository
import org.tcc.api.domain.event.DeviceStatusEvent
import org.tcc.api.domain.event.LiveEventPublisherPort
import org.tcc.api.domain.event.MeasurementFailedEvent
import org.tcc.api.domain.event.MeasurementRecordedEvent
import org.tcc.api.domain.exception.ConflictException
import java.time.Instant
import java.util.UUID

class DeviceServiceTopologyTest {

    private val householdId: UUID = Household.DEFAULT_HOUSEHOLD_ID
    private lateinit var clusterRepo: InMemoryClusterRepository
    private lateinit var deviceRepo: InMemoryDeviceModuleRepository
    private lateinit var service: DeviceService

    @BeforeEach
    fun setUp() {
        clusterRepo = InMemoryClusterRepository()
        deviceRepo = InMemoryDeviceModuleRepository(clusterRepo)
        service = DeviceService(clusterRepo, deviceRepo, NoOpLiveEventPublisher())
    }

    @Test
    fun `creates multi-level hospital hierarchy with materialized paths and subtree rollups`() {
        val site = service.createCluster(
            householdId,
            CreateClusterRequest(slug = "hospital-central", name = "Hospital Central", nodeType = "SITE")
        )
        val buildingA = service.createCluster(
            householdId,
            CreateClusterRequest(slug = "building-a", name = "Building A", parentSlug = site.slug, nodeType = "BUILDING")
        )
        val floor3 = service.createCluster(
            householdId,
            CreateClusterRequest(slug = "floor-3", name = "Floor 3", parentSlug = buildingA.slug, nodeType = "FLOOR")
        )
        val room301 = service.createCluster(
            householdId,
            CreateClusterRequest(slug = "room-301", name = "Room 301", parentSlug = floor3.slug, nodeType = "ROOM")
        )
        val room302 = service.createCluster(
            householdId,
            CreateClusterRequest(slug = "room-302", name = "Room 302", parentSlug = floor3.slug, nodeType = "ROOM")
        )

        assertEquals("/hospital-central", site.path)
        assertEquals("/hospital-central/building-a/floor-3/room-301", room301.path)

        service.handleDeviceStatus("esp32s3-scale-301", room301.slug, DeviceStatusPayload(status = "online"))
        service.handleDeviceStatus("esp32s3-spo2-301", room301.slug, DeviceStatusPayload(status = "offline"))
        service.handleDeviceStatus("esp32s3-bp-302", room302.slug, DeviceStatusPayload(status = "online"))

        val tree = service.getClusterTree(householdId)
        assertEquals(1, tree.size)
        assertEquals("hospital-central", tree.first().slug)
        assertEquals(3L, tree.first().subtreeDeviceCount)
        assertEquals(2L, tree.first().onlineDeviceCount)
        assertEquals(0L, tree.first().directDeviceCount)

        val floorDevices = service.getSubtreeDevices(householdId, "floor-3")
        assertEquals(3, floorDevices.size)
        assertTrue(floorDevices.any { it.deviceId == "esp32s3-bp-302" })
    }

    @Test
    fun `rejects duplicate cluster slug and cyclic reparenting`() {
        service.createCluster(householdId, CreateClusterRequest(slug = "site-1", name = "Site 1", nodeType = "SITE"))
        service.createCluster(
            householdId,
            CreateClusterRequest(slug = "floor-1", name = "Floor 1", parentSlug = "site-1", nodeType = "FLOOR")
        )

        assertThrows(ConflictException::class.java) {
            service.createCluster(householdId, CreateClusterRequest(slug = "site-1", name = "Duplicate"))
        }

        assertThrows(ConflictException::class.java) {
            service.updateCluster(householdId, "site-1", UpdateClusterRequest(parentSlug = "floor-1"))
        }
    }

    @Test
    fun `reparenting a zone rewrites descendant materialized paths`() {
        service.createCluster(householdId, CreateClusterRequest(slug = "bldg-a", name = "Building A", nodeType = "BUILDING"))
        service.createCluster(householdId, CreateClusterRequest(slug = "bldg-b", name = "Building B", nodeType = "BUILDING"))
        service.createCluster(
            householdId,
            CreateClusterRequest(slug = "floor-2", name = "Floor 2", parentSlug = "bldg-a", nodeType = "FLOOR")
        )
        service.createCluster(
            householdId,
            CreateClusterRequest(slug = "room-204", name = "Room 204", parentSlug = "floor-2", nodeType = "ROOM")
        )

        val moved = service.updateCluster(householdId, "floor-2", UpdateClusterRequest(parentSlug = "bldg-b"))
        assertEquals("/bldg-b/floor-2", moved.path)

        val roomAfterMove = clusterRepo.findBySlug("room-204")!!
        assertEquals("/bldg-b/floor-2/room-204", roomAfterMove.path)
    }

    private class InMemoryClusterRepository : ClusterRepository {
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

    private class InMemoryDeviceModuleRepository(
        private val clusterRepo: InMemoryClusterRepository
    ) : DeviceModuleRepository {
        private val store = LinkedHashMap<String, DeviceModule>()
        override fun save(device: DeviceModule): DeviceModule = device.also { store[it.deviceId] = it }
        override fun findByDeviceId(deviceId: String): DeviceModule? = store[deviceId]
        override fun findAllByHouseholdId(householdId: UUID): List<DeviceModule> =
            store.values.filter { clusterRepo.findById(it.clusterId)?.householdId == householdId }
        override fun countByClusterId(clusterId: UUID): Long =
            store.values.count { it.clusterId == clusterId }.toLong()
    }

    private class NoOpLiveEventPublisher : LiveEventPublisherPort {
        override fun publishMeasurementRecorded(event: MeasurementRecordedEvent) = Unit
        override fun publishMeasurementFailed(event: MeasurementFailedEvent) = Unit
        override fun publishDeviceStatus(event: DeviceStatusEvent) = Unit
    }
}
