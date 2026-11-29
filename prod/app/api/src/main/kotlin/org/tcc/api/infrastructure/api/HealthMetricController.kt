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
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.tcc.api.application.metric.HealthMetricService
import org.tcc.api.application.metric.dto.CreateHealthMetricRequest
import org.tcc.api.application.metric.dto.HealthMetricResponse
import org.tcc.api.infrastructure.security.AuthenticatedUser
import java.time.Instant
import java.util.UUID

@RestController
@RequestMapping("/api/metrics")
@Tag(name = "Health Metrics", description = "Multi-metric IoMT telemetry recording and querying")
class HealthMetricController(
    private val healthMetricService: HealthMetricService
) {

    @PostMapping
    @Operation(summary = "Record a multi-metric health reading for a household profile")
    fun createMetric(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @Valid @RequestBody request: CreateHealthMetricRequest
    ): ResponseEntity<HealthMetricResponse> {
        val created = healthMetricService.createMetric(user.householdId, request)
        return ResponseEntity.status(HttpStatus.CREATED).body(created)
    }

    @GetMapping("/by-profile/{profileId}")
    @Operation(summary = "List health metrics for a profile with optional metricType and time filters")
    fun listByProfile(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable profileId: UUID,
        @RequestParam(required = false) metricType: String?,
        @RequestParam(required = false) from: Instant?,
        @RequestParam(required = false) to: Instant?
    ): ResponseEntity<List<HealthMetricResponse>> =
        ResponseEntity.ok(
            healthMetricService.listByProfile(user.householdId, profileId, metricType, from, to)
        )

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete a health metric record")
    fun deleteMetric(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable id: UUID
    ): ResponseEntity<Void> {
        healthMetricService.deleteMetric(user.householdId, id)
        return ResponseEntity.noContent().build()
    }
}
