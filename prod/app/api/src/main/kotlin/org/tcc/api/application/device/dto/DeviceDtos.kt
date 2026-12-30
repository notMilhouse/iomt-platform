package org.tcc.api.application.device.dto

import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import jakarta.validation.constraints.Size
import org.tcc.api.domain.device.Cluster
import org.tcc.api.domain.device.DeviceModule
import java.time.Instant
import java.util.UUID

private val deviceDtoObjectMapper = ObjectMapper()
private val deviceMapTypeRef = object : TypeReference<Map<String, Any?>>() {}

data class DeviceStatusPayload(
    val status: String,
    val displayName: String? = null,
    val deviceType: String? = null,
    val firmwareVersion: String? = null,
    val capabilitiesJson: String? = null,
    val timestamp: Instant? = null
)

data class UpdateDeviceRequest(
    @field:Size(min = 1, max = 100, message = "Display name must be between 1 and 100 characters.")
    val displayName: String? = null,

    val clusterId: UUID? = null,

    @field:Size(min = 1, max = 32, message = "Device type must be between 1 and 32 characters.")
    val deviceType: String? = null,

    @field:Size(max = 64, message = "Firmware version must not exceed 64 characters.")
    val firmwareVersion: String? = null,

    val capabilitiesJson: String? = null
)

data class DeviceResponse(
    val id: UUID,
    val deviceId: String,
    val displayName: String,
    val deviceType: String,
    val clusterId: UUID,
    val clusterSlug: String,
    val clusterName: String,
    val capabilities: Map<String, Any?>,
    val firmwareVersion: String?,
    val status: String,
    val lastSeenAt: Instant?,
    val createdAt: Instant
) {
    companion object {
        fun from(device: DeviceModule, cluster: Cluster): DeviceResponse = DeviceResponse(
            id = device.id,
            deviceId = device.deviceId,
            displayName = device.displayName,
            deviceType = device.deviceType,
            clusterId = cluster.id,
            clusterSlug = cluster.slug,
            clusterName = cluster.name,
            capabilities = parseCapabilities(device.capabilitiesJson),
            firmwareVersion = device.firmwareVersion,
            status = device.status,
            lastSeenAt = device.lastSeenAt,
            createdAt = device.createdAt
        )

        private fun parseCapabilities(raw: String): Map<String, Any?> = try {
            if (raw.isBlank()) emptyMap() else deviceDtoObjectMapper.readValue(raw, deviceMapTypeRef)
        } catch (_: Exception) {
            emptyMap()
        }
    }
}

data class CreateClusterRequest(
    @field:Size(min = 1, max = 64, message = "Cluster slug must be between 1 and 64 characters.")
    val slug: String,

    @field:Size(min = 1, max = 100, message = "Cluster name must be between 1 and 100 characters.")
    val name: String,

    @field:Size(max = 200, message = "Location must not exceed 200 characters.")
    val location: String? = null,

    val parentSlug: String? = null,

    val nodeType: String? = "CLUSTER"
)

data class UpdateClusterRequest(
    @field:Size(min = 1, max = 100, message = "Cluster name must be between 1 and 100 characters.")
    val name: String? = null,

    @field:Size(max = 200, message = "Location must not exceed 200 characters.")
    val location: String? = null,

    val parentSlug: String? = null,

    val clearParent: Boolean = false,

    val nodeType: String? = null
)

data class ClusterResponse(
    val id: UUID,
    val slug: String,
    val name: String,
    val location: String?,
    val parentId: UUID?,
    val nodeType: String,
    val path: String,
    val deviceCount: Long,
    val subtreeDeviceCount: Long,
    val createdAt: Instant
) {
    companion object {
        fun from(
            cluster: Cluster,
            deviceCount: Long,
            subtreeDeviceCount: Long = deviceCount
        ): ClusterResponse = ClusterResponse(
            id = cluster.id,
            slug = cluster.slug,
            name = cluster.name,
            location = cluster.location,
            parentId = cluster.parentId,
            nodeType = cluster.nodeType.name,
            path = cluster.path,
            deviceCount = deviceCount,
            subtreeDeviceCount = subtreeDeviceCount,
            createdAt = cluster.createdAt
        )
    }
}

data class ClusterTreeNodeResponse(
    val id: UUID,
    val slug: String,
    val name: String,
    val location: String?,
    val nodeType: String,
    val path: String,
    val directDeviceCount: Long,
    val subtreeDeviceCount: Long,
    val onlineDeviceCount: Long,
    val children: List<ClusterTreeNodeResponse> = emptyList()
)
