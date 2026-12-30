package org.tcc.api.infrastructure.persistence.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.tcc.api.domain.device.Cluster
import org.tcc.api.domain.device.ClusterNodeType
import org.tcc.api.domain.device.DeviceModule
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "cluster")
class ClusterJPAEntity(
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    val id: UUID,

    @Column(name = "household_id", nullable = false)
    val householdId: UUID,

    @Column(name = "slug", nullable = false, unique = true, length = 64)
    val slug: String,

    @Column(name = "name", nullable = false, length = 100)
    var name: String,

    @Column(name = "location", length = 200)
    var location: String?,

    @Column(name = "parent_id")
    var parentId: UUID? = null,

    @Column(name = "node_type", nullable = false, length = 32)
    var nodeType: String = ClusterNodeType.CLUSTER.name,

    @Column(name = "path", nullable = false, length = 512)
    var path: String = "/$slug",

    @Column(name = "created_at", nullable = false, updatable = false)
    val createdAt: Instant
) {
    fun toDomain(): Cluster = Cluster(
        id = id,
        householdId = householdId,
        slug = slug,
        name = name,
        location = location,
        createdAt = createdAt,
        parentId = parentId,
        nodeType = ClusterNodeType.fromString(nodeType),
        path = path
    )

    companion object {
        fun fromDomain(cluster: Cluster): ClusterJPAEntity = ClusterJPAEntity(
            id = cluster.id,
            householdId = cluster.householdId,
            slug = cluster.slug,
            name = cluster.name,
            location = cluster.location,
            parentId = cluster.parentId,
            nodeType = cluster.nodeType.name,
            path = cluster.path,
            createdAt = cluster.createdAt
        )
    }
}

@Entity
@Table(name = "device_module")
class DeviceModuleJPAEntity(
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    val id: UUID,

    @Column(name = "cluster_id", nullable = false)
    var clusterId: UUID,

    @Column(name = "device_id", nullable = false, unique = true, length = 64)
    val deviceId: String,

    @Column(name = "display_name", nullable = false, length = 100)
    var displayName: String,

    @Column(name = "device_type", nullable = false, length = 32)
    var deviceType: String,

    @Column(name = "capabilities_json", nullable = false, columnDefinition = "text")
    var capabilitiesJson: String,

    @Column(name = "firmware_version", length = 64)
    var firmwareVersion: String?,

    @Column(name = "status", nullable = false, length = 16)
    var status: String,

    @Column(name = "last_seen_at")
    var lastSeenAt: Instant?,

    @Column(name = "created_at", nullable = false, updatable = false)
    val createdAt: Instant
) {
    fun toDomain(): DeviceModule = DeviceModule(
        id = id,
        clusterId = clusterId,
        deviceId = deviceId,
        displayName = displayName,
        deviceType = deviceType,
        capabilitiesJson = capabilitiesJson,
        firmwareVersion = firmwareVersion,
        status = status,
        lastSeenAt = lastSeenAt,
        createdAt = createdAt
    )

    companion object {
        fun fromDomain(device: DeviceModule): DeviceModuleJPAEntity = DeviceModuleJPAEntity(
            id = device.id,
            clusterId = device.clusterId,
            deviceId = device.deviceId,
            displayName = device.displayName,
            deviceType = device.deviceType,
            capabilitiesJson = device.capabilitiesJson,
            firmwareVersion = device.firmwareVersion,
            status = device.status,
            lastSeenAt = device.lastSeenAt,
            createdAt = device.createdAt
        )
    }
}
