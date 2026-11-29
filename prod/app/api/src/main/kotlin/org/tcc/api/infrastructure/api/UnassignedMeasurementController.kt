package org.tcc.api.infrastructure.api

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.tcc.api.application.measurement.dto.MeasurementResponse
import org.tcc.api.application.unassigned.UnassignedMeasurementService
import org.tcc.api.application.unassigned.dto.ClaimUnassignedMeasurementRequest
import org.tcc.api.application.unassigned.dto.UnassignedMeasurementResponse
import org.tcc.api.infrastructure.security.AuthenticatedUser
import java.util.UUID

@RestController
@RequestMapping("/api/measurements/unassigned")
@Tag(name = "Unassigned Measurements", description = "Review queue for unmatched edge weigh-ins")
class UnassignedMeasurementController(
    private val unassignedMeasurementService: UnassignedMeasurementService
) {

    @GetMapping
    @Operation(summary = "List pending unassigned measurements for the authenticated household")
    fun listUnassigned(
        @AuthenticationPrincipal user: AuthenticatedUser
    ): ResponseEntity<List<UnassignedMeasurementResponse>> =
        ResponseEntity.ok(unassignedMeasurementService.listByHousehold(user.householdId))

    @PostMapping("/{id}/claim")
    @Operation(summary = "Claim an unassigned measurement for a household profile")
    fun claimUnassigned(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable id: UUID,
        @Valid @RequestBody request: ClaimUnassignedMeasurementRequest
    ): ResponseEntity<MeasurementResponse> {
        val measurement = unassignedMeasurementService.claim(user.householdId, id, request.profileId)
        return ResponseEntity.status(HttpStatus.CREATED).body(measurement)
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Discard an unassigned measurement")
    fun deleteUnassigned(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable id: UUID
    ): ResponseEntity<Void> {
        unassignedMeasurementService.delete(user.householdId, id)
        return ResponseEntity.noContent().build()
    }
}
