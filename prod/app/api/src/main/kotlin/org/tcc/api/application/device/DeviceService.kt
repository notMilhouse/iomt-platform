package org.tcc.api.application.device

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.tcc.api.application.device.dto.ClusterResponse
import org.tcc.api.application.device.dto.ClusterTreeNodeResponse
import org.tcc.api.application.device.dto.CreateClusterRequest
import org.tcc.api.application.device.dto.DeviceResponse
import org.tcc.api.application.device.dto.DeviceStatusPayload
import org.tcc.api.application.device.dto.UpdateClusterRequest
import org.tcc.api.application.device.dto.UpdateDeviceRequest
import org.tcc.api.domain.auth.Household
import org.tcc.api.domain.device.Cluster
import org.tcc.api.domain.device.ClusterNodeType
import org.tcc.api.domain.device.ClusterRepository
import org.tcc.api.domain.device.DeviceModule
import org.tcc.api.domain.device.DeviceModuleRepository
import org.tcc.api.domain.event.DeviceStatusEvent
import org.tcc.api.domain.event.LiveEventPublisherPort
import org.tcc.api.domain.exception.ConflictException
import org.tcc.api.domain.exception.ResourceNotFoundException
import java.time.Instant
import java.util.UUID

@Service
class DeviceService(
    private val clusterRepository: ClusterRepository,
    private val deviceModuleRepository: DeviceModuleRepository,
    private val liveEventPublisher: LiveEventPublisherPort
) {
    private val logger = LoggerFactory.getLogger(javaClass)

    @Transactional
    fun handleDeviceStatus(
        deviceId: String,
        clusterSlug: String? = null,
        payload: DeviceStatusPayload
    ): DeviceModule {
        val now = payload.timestamp ?: Instant.now()
        val normalizedStatus = normalizeStatus(payload.status)
        val cluster = resolveOrCreateCluster(clusterSlug)
        val existing = deviceModuleRepository.findByDeviceId(deviceId)

        val updated = if (existing != null) {
            existing.copy(
                clusterId = if (clusterSlug != null) cluster.id else existing.clusterId,
                displayName = payload.displayName?.trim()?.takeIf { it.isNotEmpty() } ?: existing.displayName,
                deviceType = payload.deviceType?.trim()?.takeIf { it.isNotEmpty() } ?: existing.deviceType,
                capabilitiesJson = payload.capabilitiesJson?.takeIf { it.isNotBlank() } ?: existing.capabilitiesJson,
                firmwareVersion = payload.firmwareVersion?.trim()?.takeIf { it.isNotEmpty() } ?: existing.firmwareVersion,
                status = normalizedStatus,
                lastSeenAt = now
            )
        } else {
            DeviceModule.create(
                clusterId = cluster.id,
                deviceId = deviceId,
                displayName = payload.displayName?.trim()?.takeIf { it.isNotEmpty() } ?: deviceId,
                deviceType = payload.deviceType?.trim()?.takeIf { it.isNotEmpty() } ?: inferDeviceType(deviceId),
                capabilitiesJson = payload.capabilitiesJson?.takeIf { it.isNotBlank() } ?: "{}",
                firmwareVersion = payload.firmwareVersion,
                status = normalizedStatus,
                lastSeenAt = now,
                createdAt = now
            )
        }

        val saved = deviceModuleRepository.save(updated)
        val resolvedCluster = clusterRepository.findById(saved.clusterId) ?: cluster

        logger.info(
            "Updated device status (deviceId={}, cluster={}, status={}, firmware={})",
            saved.deviceId,
            resolvedCluster.slug,
            saved.status,
            saved.firmwareVersion
        )

        runCatching {
            liveEventPublisher.publishDeviceStatus(
                DeviceStatusEvent(
                    householdId = resolvedCluster.householdId,
                    clusterSlug = resolvedCluster.slug,
                    deviceId = saved.deviceId,
                    displayName = saved.displayName,
                    deviceType = saved.deviceType,
                    status = saved.status,
                    firmwareVersion = saved.firmwareVersion,
                    lastSeenAt = saved.lastSeenAt ?: now
                )
            )
        }.onFailure {
            logger.warn("Failed to broadcast device status SSE event for {}: {}", saved.deviceId, it.message)
        }

        return saved
    }

    @Transactional
    fun resolveOrCreateCluster(clusterSlug: String?): Cluster {
        val slug = clusterSlug?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            ?: Cluster.DEFAULT_CLUSTER_SLUG
        return clusterRepository.findBySlug(slug)
            ?: clusterRepository.save(
                Cluster.create(
                    householdId = Household.DEFAULT_HOUSEHOLD_ID,
                    slug = slug,
                    name = slug.split("-", "_")
                        .filter { it.isNotBlank() }
                        .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
                        .ifBlank { slug }
                )
            )
    }

    @Transactional(readOnly = true)
    fun resolveHouseholdIdForDevice(deviceId: String, clusterSlug: String? = null): UUID {
        val device = deviceModuleRepository.findByDeviceId(deviceId)
        if (device != null) {
            val cluster = clusterRepository.findById(device.clusterId)
            if (cluster != null) return cluster.householdId
        }
        if (!clusterSlug.isNullOrBlank()) {
            val cluster = clusterRepository.findBySlug(clusterSlug.trim().lowercase())
            if (cluster != null) return cluster.householdId
        }
        return Household.DEFAULT_HOUSEHOLD_ID
    }

    @Transactional(readOnly = true)
    fun resolveClusterIdForDevice(deviceId: String, clusterSlug: String? = null): UUID? {
        if (!clusterSlug.isNullOrBlank()) {
            val cluster = clusterRepository.findBySlug(clusterSlug.trim().lowercase())
            if (cluster != null) return cluster.id
        }
        val device = deviceModuleRepository.findByDeviceId(deviceId)
        return device?.clusterId
    }

    @Transactional(readOnly = true)
    fun listDevices(householdId: UUID): List<DeviceResponse> {
        val clusters = clusterRepository.findAllByHouseholdId(householdId).associateBy { it.id }
        return deviceModuleRepository.findAllByHouseholdId(householdId).mapNotNull { device ->
            val cluster = clusters[device.clusterId] ?: return@mapNotNull null
            DeviceResponse.from(device, cluster)
        }
    }

    @Transactional(readOnly = true)
    fun getDevice(householdId: UUID, deviceId: String): DeviceResponse {
        val device = deviceModuleRepository.findByDeviceId(deviceId)
            ?: throw ResourceNotFoundException("Device not found with deviceId: $deviceId")
        val cluster = clusterRepository.findByIdAndHouseholdId(device.clusterId, householdId)
            ?: throw ResourceNotFoundException("Device not found with deviceId: $deviceId")
        return DeviceResponse.from(device, cluster)
    }

    @Transactional
    fun updateDevice(householdId: UUID, deviceId: String, request: UpdateDeviceRequest): DeviceResponse {
        val existing = deviceModuleRepository.findByDeviceId(deviceId)
            ?: throw ResourceNotFoundException("Device not found with deviceId: $deviceId")
        val currentCluster = clusterRepository.findByIdAndHouseholdId(existing.clusterId, householdId)
            ?: throw ResourceNotFoundException("Device not found with deviceId: $deviceId")

        val targetCluster = if (request.clusterId != null && request.clusterId != existing.clusterId) {
            clusterRepository.findByIdAndHouseholdId(request.clusterId, householdId)
                ?: throw ResourceNotFoundException("Cluster not found with id: ${request.clusterId}")
        } else {
            currentCluster
        }

        val updated = existing.copy(
            clusterId = targetCluster.id,
            displayName = request.displayName?.trim()?.takeIf { it.isNotEmpty() } ?: existing.displayName,
            deviceType = request.deviceType?.trim()?.takeIf { it.isNotEmpty() } ?: existing.deviceType,
            firmwareVersion = request.firmwareVersion?.trim()?.takeIf { it.isNotEmpty() } ?: existing.firmwareVersion,
            capabilitiesJson = request.capabilitiesJson?.takeIf { it.isNotBlank() } ?: existing.capabilitiesJson
        )

        val saved = deviceModuleRepository.save(updated)
        return DeviceResponse.from(saved, targetCluster)
    }

    @Transactional(readOnly = true)
    fun listClusters(householdId: UUID): List<ClusterResponse> {
        val clusters = clusterRepository.findAllByHouseholdId(householdId)
        val devicesByClusterId = deviceModuleRepository.findAllByHouseholdId(householdId).groupBy { it.clusterId }
        return clusters.map { cluster ->
            val directCount = devicesByClusterId[cluster.id]?.size?.toLong() ?: 0L
            val subtreeCount = clusters
                .filter { it.path == cluster.path || it.path.startsWith("${cluster.path}/") }
                .sumOf { descendant -> devicesByClusterId[descendant.id]?.size?.toLong() ?: 0L }
            ClusterResponse.from(cluster, directCount, subtreeCount)
        }
    }

    @Transactional
    fun createCluster(householdId: UUID, request: CreateClusterRequest): ClusterResponse {
        val slug = request.slug.trim().lowercase()
        if (clusterRepository.findBySlug(slug) != null) {
            throw ConflictException("Cluster already exists with slug: $slug")
        }

        val parent = request.parentSlug?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { parentSlug ->
            clusterRepository.findBySlug(parentSlug)
                ?.takeIf { it.householdId == householdId }
                ?: throw ResourceNotFoundException("Parent cluster not found with slug: $parentSlug")
        }

        val nodeType = ClusterNodeType.fromString(request.nodeType)
        val created = clusterRepository.save(
            Cluster.create(
                householdId = householdId,
                slug = slug,
                name = request.name,
                location = request.location,
                parentId = parent?.id,
                nodeType = nodeType,
                parentPath = parent?.path
            )
        )
        return ClusterResponse.from(created, deviceCount = 0L, subtreeDeviceCount = 0L)
    }

    @Transactional
    fun updateCluster(householdId: UUID, slug: String, request: UpdateClusterRequest): ClusterResponse {
        val normalizedSlug = slug.trim().lowercase()
        val existing = clusterRepository.findBySlug(normalizedSlug)
            ?.takeIf { it.householdId == householdId }
            ?: throw ResourceNotFoundException("Cluster not found with slug: $normalizedSlug")

        val newParent: Cluster? = when {
            request.clearParent -> null
            !request.parentSlug.isNullOrBlank() -> {
                val parentSlug = request.parentSlug.trim().lowercase()
                val candidate = clusterRepository.findBySlug(parentSlug)
                    ?.takeIf { it.householdId == householdId }
                    ?: throw ResourceNotFoundException("Parent cluster not found with slug: $parentSlug")
                if (candidate.id == existing.id || candidate.path.startsWith("${existing.path}/")) {
                    throw ConflictException("Cannot move cluster '$normalizedSlug' under itself or its descendant '$parentSlug'.")
                }
                candidate
            }
            else -> existing.parentId?.let { clusterRepository.findByIdAndHouseholdId(it, householdId) }
        }

        val newNodeType = if (!request.nodeType.isNullOrBlank()) {
            ClusterNodeType.fromString(request.nodeType)
        } else {
            existing.nodeType
        }
        val oldPath = existing.path
        val newPath = Cluster.buildPath(newParent?.path, existing.slug)

        val updated = clusterRepository.save(
            existing.copy(
                name = request.name?.trim()?.takeIf { it.isNotEmpty() } ?: existing.name,
                location = request.location?.trim()?.takeIf { it.isNotEmpty() } ?: existing.location,
                parentId = newParent?.id,
                nodeType = newNodeType,
                path = newPath
            )
        )

        if (newPath != oldPath) {
            val descendants = clusterRepository.findByHouseholdIdAndPathPrefix(householdId, oldPath)
                .filter { it.id != existing.id }
            descendants.forEach { descendant ->
                val updatedDescendantPath = newPath + descendant.path.removePrefix(oldPath)
                clusterRepository.save(descendant.copy(path = updatedDescendantPath))
            }
        }

        val allClusters = clusterRepository.findAllByHouseholdId(householdId)
        val devicesByClusterId = deviceModuleRepository.findAllByHouseholdId(householdId).groupBy { it.clusterId }
        val directCount = devicesByClusterId[updated.id]?.size?.toLong() ?: 0L
        val subtreeCount = allClusters
            .filter { it.path == updated.path || it.path.startsWith("${updated.path}/") }
            .sumOf { d -> devicesByClusterId[d.id]?.size?.toLong() ?: 0L }
        return ClusterResponse.from(updated, directCount, subtreeCount)
    }

    @Transactional(readOnly = true)
    fun getClusterTree(householdId: UUID): List<ClusterTreeNodeResponse> {
        val clusters = clusterRepository.findAllByHouseholdId(householdId)
        val devicesByClusterId = deviceModuleRepository.findAllByHouseholdId(householdId).groupBy { it.clusterId }
        val childrenByParentId = clusters.groupBy { it.parentId }

        fun buildNode(cluster: Cluster): ClusterTreeNodeResponse {
            val directDevices = devicesByClusterId[cluster.id].orEmpty()
            val childNodes = childrenByParentId[cluster.id]
                .orEmpty()
                .sortedBy { it.slug }
                .map { buildNode(it) }
            val subtreeCount = directDevices.size.toLong() + childNodes.sumOf { it.subtreeDeviceCount }
            val onlineCount = directDevices.count { it.status == DeviceModule.STATUS_ONLINE }.toLong() +
                childNodes.sumOf { it.onlineDeviceCount }
            return ClusterTreeNodeResponse(
                id = cluster.id,
                slug = cluster.slug,
                name = cluster.name,
                location = cluster.location,
                nodeType = cluster.nodeType.name,
                path = cluster.path,
                directDeviceCount = directDevices.size.toLong(),
                subtreeDeviceCount = subtreeCount,
                onlineDeviceCount = onlineCount,
                children = childNodes
            )
        }

        return childrenByParentId[null]
            .orEmpty()
            .sortedBy { it.slug }
            .map { buildNode(it) }
    }

    @Transactional(readOnly = true)
    fun getSubtreeDevices(householdId: UUID, slug: String): List<DeviceResponse> {
        val normalizedSlug = slug.trim().lowercase()
        val root = clusterRepository.findBySlug(normalizedSlug)
            ?.takeIf { it.householdId == householdId }
            ?: throw ResourceNotFoundException("Cluster not found with slug: $normalizedSlug")
        val subtreeClusters = clusterRepository.findByHouseholdIdAndPathPrefix(householdId, root.path)
            .associateBy { it.id }
        return deviceModuleRepository.findAllByHouseholdId(householdId)
            .mapNotNull { device ->
                val cluster = subtreeClusters[device.clusterId] ?: return@mapNotNull null
                DeviceResponse.from(device, cluster)
            }
    }

    private fun normalizeStatus(raw: String): String =
        when (raw.trim().lowercase()) {
            DeviceModule.STATUS_ONLINE -> DeviceModule.STATUS_ONLINE
            DeviceModule.STATUS_OFFLINE -> DeviceModule.STATUS_OFFLINE
            else -> raw.trim().lowercase().take(16).ifBlank { DeviceModule.STATUS_OFFLINE }
        }

    private fun inferDeviceType(deviceId: String): String =
        if (deviceId.lowercase().contains("esp32")) "esp32s3" else "simulator"
}
