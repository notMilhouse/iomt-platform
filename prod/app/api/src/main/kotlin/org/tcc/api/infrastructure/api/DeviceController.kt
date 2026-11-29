package org.tcc.api.infrastructure.api

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.tcc.api.application.device.DeviceService
import org.tcc.api.application.device.dto.ClusterResponse
import org.tcc.api.application.device.dto.DeviceResponse
import org.tcc.api.application.device.dto.UpdateDeviceRequest
import org.tcc.api.infrastructure.security.AuthenticatedUser

@RestController
@RequestMapping("/api")
@Tag(name = "Devices & Clusters", description = "IoMT device registry, live presence status, and cluster topology")
class DeviceController(
    private val deviceService: DeviceService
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
    @Operation(summary = "List IoMT device clusters in the authenticated household")
    fun listClusters(
        @AuthenticationPrincipal user: AuthenticatedUser
    ): ResponseEntity<List<ClusterResponse>> =
        ResponseEntity.ok(deviceService.listClusters(user.householdId))
}
