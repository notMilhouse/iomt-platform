package org.tcc.api.infrastructure.api

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.tcc.api.application.device.DeviceService
import org.tcc.api.application.device.dto.ClusterResponse
import org.tcc.api.application.device.dto.ClusterTreeNodeResponse
import org.tcc.api.application.device.dto.CreateClusterRequest
import org.tcc.api.application.device.dto.DeviceResponse
import org.tcc.api.application.device.dto.UpdateClusterRequest
import org.tcc.api.application.device.dto.UpdateDeviceRequest
import org.tcc.api.application.metric.HealthMetricService
import org.tcc.api.application.metric.dto.HealthMetricResponse
import org.tcc.api.application.metric.dto.SubtreeMetricSummaryResponse
import org.tcc.api.infrastructure.security.AuthenticatedUser
import java.time.Instant

@RestController
@RequestMapping("/api")
@Tag(name = "Devices & Clusters", description = "IoMT device registry, live presence status, and cluster topology")
class DeviceController(
    private val deviceService: DeviceService,
    private val healthMetricService: HealthMetricService
) {

    @GetMapping("/devices")
    @Operation(summary = "List registered IoMT devices in the authenticated household")
    fun listDevices(
        @AuthenticationPrincipal user: AuthenticatedUser
    ): ResponseEntity<List<DeviceResponse>> =
        ResponseEntity.ok(deviceService.listDevices(user.householdId))

    @GetMapping("/devices/{deviceId}")
    @Operation(summary = "Get details for a single registered IoMT device")
    fun getDevice(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable deviceId: String
    ): ResponseEntity<DeviceResponse> =
        ResponseEntity.ok(deviceService.getDevice(user.householdId, deviceId))

    @PutMapping("/devices/{deviceId}")
    @Operation(summary = "Update a device's display name, cluster assignment, or metadata (ADMIN only)")
    fun updateDevice(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable deviceId: String,
        @Valid @RequestBody request: UpdateDeviceRequest
    ): ResponseEntity<DeviceResponse> =
        ResponseEntity.ok(deviceService.updateDevice(user.householdId, deviceId, request))

    @GetMapping("/clusters")
    @Operation(summary = "List IoMT device clusters and zones in the authenticated household")
    fun listClusters(
        @AuthenticationPrincipal user: AuthenticatedUser
    ): ResponseEntity<List<ClusterResponse>> =
        ResponseEntity.ok(deviceService.listClusters(user.householdId))

    @GetMapping("/clusters/tree")
    @Operation(summary = "Get the full hierarchical topology tree (SITE -> BUILDING -> FLOOR -> WARD -> ROOM -> CLUSTER)")
    fun getClusterTree(
        @AuthenticationPrincipal user: AuthenticatedUser
    ): ResponseEntity<List<ClusterTreeNodeResponse>> =
        ResponseEntity.ok(deviceService.getClusterTree(user.householdId))

    @PostMapping("/clusters")
    @Operation(summary = "Create a new IoMT zone or cluster node in the hierarchy")
    fun createCluster(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @Valid @RequestBody request: CreateClusterRequest
    ): ResponseEntity<ClusterResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(deviceService.createCluster(user.householdId, request))

    @PutMapping("/clusters/{slug}")
    @Operation(summary = "Update a cluster/zone name, location, nodeType, or parent (reparenting updates descendant paths)")
    fun updateCluster(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable slug: String,
        @Valid @RequestBody request: UpdateClusterRequest
    ): ResponseEntity<ClusterResponse> =
        ResponseEntity.ok(deviceService.updateCluster(user.householdId, slug, request))

    @GetMapping("/clusters/{slug}/subtree/devices")
    @Operation(summary = "List all devices attached to a cluster/zone and all of its descendants")
    fun getSubtreeDevices(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable slug: String
    ): ResponseEntity<List<DeviceResponse>> =
        ResponseEntity.ok(deviceService.getSubtreeDevices(user.householdId, slug))

    @GetMapping("/clusters/{slug}/subtree/metrics")
    @Operation(summary = "List health metrics emitted from a cluster/zone and all of its descendants")
    fun getSubtreeMetrics(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable slug: String,
        @RequestParam(required = false) metricType: String?,
        @RequestParam(required = false) from: Instant?,
        @RequestParam(required = false) to: Instant?,
        @RequestParam(defaultValue = "500") limit: Int
    ): ResponseEntity<List<HealthMetricResponse>> =
        ResponseEntity.ok(
            healthMetricService.listByClusterSubtree(user.householdId, slug, metricType, from, to, limit)
        )

    @GetMapping("/clusters/{slug}/subtree/metrics/summary")
    @Operation(summary = "Summarize health metrics (count, avg, min, max) across a cluster/zone subtree")
    fun getSubtreeMetricsSummary(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable slug: String,
        @RequestParam(required = false) from: Instant?,
        @RequestParam(required = false) to: Instant?
    ): ResponseEntity<SubtreeMetricSummaryResponse> =
        ResponseEntity.ok(
            healthMetricService.summarizeByClusterSubtree(user.householdId, slug, from, to)
        )
}
