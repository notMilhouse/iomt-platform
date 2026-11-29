package org.tcc.api.infrastructure.api

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.data.web.PageableDefault
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.tcc.api.application.measurement.MeasurementService
import org.tcc.api.application.measurement.dto.CreateMeasurementRequest
import org.tcc.api.application.measurement.dto.MeasurementResponse
import org.tcc.api.infrastructure.security.AuthenticatedUser
import java.time.Instant
import java.util.UUID

@RestController
@RequestMapping("/api/measurements")
@Tag(name = "Measurements", description = "Weight measurement recording and history queries")
class MeasurementController(
    private val measurementService: MeasurementService
) {

    @PostMapping
    @Operation(summary = "Record a manual weight measurement for a household profile")
    fun createMeasurement(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @Valid @RequestBody request: CreateMeasurementRequest
    ): ResponseEntity<MeasurementResponse> {
        val measurement = measurementService.createManualMeasurement(request, user.householdId)
        return ResponseEntity.status(HttpStatus.CREATED).body(measurement)
    }

    @GetMapping
    @Operation(summary = "List household measurements with optional profile and time range filters")
    fun listMeasurements(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestParam(required = false) profileId: UUID?,
        @RequestParam(required = false) from: Instant?,
        @RequestParam(required = false) to: Instant?,
        @PageableDefault(size = 20, sort = ["measuredAt"], direction = Sort.Direction.DESC)
        pageable: Pageable
    ): ResponseEntity<Page<MeasurementResponse>> =
        ResponseEntity.ok(measurementService.listAll(profileId, from, to, pageable, user.householdId))

    @GetMapping("/{id}")
    @Operation(summary = "Get a single weight measurement by ID")
    fun getMeasurement(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable id: UUID
    ): ResponseEntity<MeasurementResponse> =
        ResponseEntity.ok(measurementService.getMeasurement(id, user.householdId))

    @GetMapping("/by-profile/{profileId}")
    @Operation(summary = "List all measurements for a profile ordered by measuredAt DESC")
    fun listByProfile(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable profileId: UUID,
        @RequestParam(required = false) from: Instant?,
        @RequestParam(required = false) to: Instant?
    ): ResponseEntity<List<MeasurementResponse>> =
        ResponseEntity.ok(measurementService.listByProfile(profileId, from, to, user.householdId))

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete a weight measurement")
    fun deleteMeasurement(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable id: UUID
    ): ResponseEntity<Void> {
        measurementService.deleteMeasurement(id, user.householdId)
        return ResponseEntity.noContent().build()
    }
}
