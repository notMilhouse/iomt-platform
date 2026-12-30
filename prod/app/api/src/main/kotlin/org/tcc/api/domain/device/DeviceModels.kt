package org.tcc.api.domain.device

import java.time.Instant
import java.util.UUID

enum class ClusterNodeType {
    SITE,
    BUILDING,
    FLOOR,
    WARD,
    ROOM,
    CLUSTER;

    companion object {
        fun fromString(raw: String?): ClusterNodeType {
            val normalized = raw?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return CLUSTER
            return entries.firstOrNull { it.name == normalized }
                ?: throw IllegalArgumentException(
                    "Invalid nodeType '$raw'. Allowed values: ${entries.joinToString(", ") { it.name }}."
                )
        }
    }
}

data class Cluster(
    val id: UUID,
    val householdId: UUID,
    val slug: String,
    val name: String,
    val location: String?,
    val createdAt: Instant,
    val parentId: UUID? = null,
    val nodeType: ClusterNodeType = ClusterNodeType.CLUSTER,
    val path: String = "/${slug.trim().lowercase()}"
) {
    init {
        require(slug.isNotBlank() && slug.length <= 64) { "Cluster slug must be 1..64 characters." }
        require(name.isNotBlank() && name.length <= 100) { "Cluster name must be 1..100 characters." }
        require(path.startsWith("/") && path.length <= 512) { "Cluster path must start with '/' and be <= 512 characters." }
    }

    companion object {
        const val DEFAULT_CLUSTER_SLUG = "home-main"
        val DEFAULT_CLUSTER_ID: UUID = UUID.fromString("00000000-0000-0000-0000-000000000010")

        fun buildPath(parentPath: String?, slug: String): String {
            val cleanSlug = slug.trim().lowercase()
            return if (parentPath.isNullOrBlank() || parentPath == "/") {
                "/$cleanSlug"
            } else {
                "${parentPath.trimEnd('/')}/$cleanSlug"
            }
        }

        fun create(
            householdId: UUID,
            slug: String,
            name: String,
            location: String? = null,
            now: Instant = Instant.now(),
            parentId: UUID? = null,
            nodeType: ClusterNodeType = ClusterNodeType.CLUSTER,
            parentPath: String? = null
        ): Cluster {
            val cleanSlug = slug.trim().lowercase()
            return Cluster(
                id = UUID.randomUUID(),
                householdId = householdId,
                slug = cleanSlug,
                name = name.trim(),
                location = location?.trim()?.takeIf { it.isNotEmpty() },
                createdAt = now,
                parentId = parentId,
                nodeType = nodeType,
                path = buildPath(parentPath, cleanSlug)
            )
        }
    }
}

data class DeviceModule(
    val id: UUID,
    val clusterId: UUID,
    val deviceId: String,
    val displayName: String,
    val deviceType: String,
    val capabilitiesJson: String = "{}",
    val firmwareVersion: String?,
    val status: String = STATUS_OFFLINE,
    val lastSeenAt: Instant?,
    val createdAt: Instant
) {
    init {
        require(deviceId.isNotBlank() && deviceId.length <= 64) { "Device ID must be 1..64 characters." }
        require(displayName.isNotBlank() && displayName.length <= 100) { "Display name must be 1..100 characters." }
        require(deviceType.isNotBlank() && deviceType.length <= 32) { "Device type must be 1..32 characters." }
    }

    companion object {
        const val STATUS_ONLINE = "online"
        const val STATUS_OFFLINE = "offline"

        fun create(
            clusterId: UUID,
            deviceId: String,
            displayName: String,
            deviceType: String,
            capabilitiesJson: String = "{}",
            firmwareVersion: String? = null,
            status: String = STATUS_ONLINE,
            lastSeenAt: Instant? = Instant.now(),
            createdAt: Instant = Instant.now()
        ): DeviceModule = DeviceModule(
            id = UUID.randomUUID(),
            clusterId = clusterId,
            deviceId = deviceId.trim(),
            displayName = displayName.trim(),
            deviceType = deviceType.trim(),
            capabilitiesJson = capabilitiesJson.ifBlank { "{}" },
            firmwareVersion = firmwareVersion?.trim()?.takeIf { it.isNotEmpty() },
            status = status.trim().lowercase(),
            lastSeenAt = lastSeenAt,
            createdAt = createdAt
        )
    }
}

interface ClusterRepository {
    fun save(cluster: Cluster): Cluster
    fun findById(id: UUID): Cluster?
    fun findByIdAndHouseholdId(id: UUID, householdId: UUID): Cluster?
    fun findBySlug(slug: String): Cluster?
    fun findAllByHouseholdId(householdId: UUID): List<Cluster>
    fun findByHouseholdIdAndPathPrefix(householdId: UUID, pathPrefix: String): List<Cluster>
}

interface DeviceModuleRepository {
    fun save(device: DeviceModule): DeviceModule
    fun findByDeviceId(deviceId: String): DeviceModule?
    fun findAllByHouseholdId(householdId: UUID): List<DeviceModule>
    fun countByClusterId(clusterId: UUID): Long
}
