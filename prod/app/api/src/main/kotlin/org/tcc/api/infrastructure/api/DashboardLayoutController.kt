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
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.tcc.api.application.sdui.CreateDashboardLayoutRequest
import org.tcc.api.application.sdui.DashboardLayoutResponse
import org.tcc.api.application.sdui.DashboardLayoutService
import org.tcc.api.application.sdui.UpdateDashboardLayoutRequest
import org.tcc.api.infrastructure.security.AuthenticatedUser

@RestController
@RequestMapping("/api/sdui/layouts")
@Tag(name = "SDUI Dashboards", description = "Server-Driven UI dashboard layout registry for web and mobile clients")
class DashboardLayoutController(
    private val service: DashboardLayoutService
) {

    @GetMapping
    @Operation(summary = "List SDUI dashboard layouts in the authenticated household")
    fun listLayouts(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestParam(required = false) vertical: String?
    ): ResponseEntity<List<DashboardLayoutResponse>> =
        ResponseEntity.ok(service.listLayouts(user.householdId, vertical))

    @GetMapping("/{slug}")
    @Operation(summary = "Fetch a single SDUI dashboard layout by slug")
    fun getLayout(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable slug: String
    ): ResponseEntity<DashboardLayoutResponse> =
        ResponseEntity.ok(service.getLayout(user.householdId, slug))

    @PostMapping
    @Operation(summary = "Create a new SDUI dashboard layout")
    fun createLayout(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @Valid @RequestBody request: CreateDashboardLayoutRequest
    ): ResponseEntity<DashboardLayoutResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(service.createLayout(user.householdId, request))

    @PutMapping("/{slug}")
    @Operation(summary = "Update an existing SDUI dashboard layout (increments version)")
    fun updateLayout(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable slug: String,
        @Valid @RequestBody request: UpdateDashboardLayoutRequest
    ): ResponseEntity<DashboardLayoutResponse> =
        ResponseEntity.ok(service.updateLayout(user.householdId, slug, request))

    @DeleteMapping("/{slug}")
    @Operation(summary = "Delete an SDUI dashboard layout")
    fun deleteLayout(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable slug: String
    ): ResponseEntity<Void> {
        service.deleteLayout(user.householdId, slug)
        return ResponseEntity.noContent().build()
    }
}
