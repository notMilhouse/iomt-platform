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

data class ClusterResponse(
    val id: UUID,
    val slug: String,
    val name: String,
    val location: String?,
    val deviceCount: Long,
    val createdAt: Instant
) {
    companion object {
        fun from(cluster: Cluster, deviceCount: Long): ClusterResponse = ClusterResponse(
            id = cluster.id,
            slug = cluster.slug,
            name = cluster.name,
            location = cluster.location,
            deviceCount = deviceCount,
            createdAt = cluster.createdAt
        )
    }
}
