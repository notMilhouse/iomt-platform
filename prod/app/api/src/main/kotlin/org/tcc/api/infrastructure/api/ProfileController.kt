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
import org.springframework.web.bind.annotation.RestController
import org.tcc.api.application.profile.ProfileService
import org.tcc.api.application.profile.dto.CreateProfileRequest
import org.tcc.api.application.profile.dto.ProfileResponse
import org.tcc.api.application.profile.dto.UpdateProfileRequest
import org.tcc.api.infrastructure.security.AuthenticatedUser
import java.util.UUID

@RestController
@RequestMapping("/api/profiles")
@Tag(name = "Profiles", description = "Household-scoped user profile management")
class ProfileController(
    private val profileService: ProfileService
) {

    @PostMapping
    @Operation(summary = "Create a new profile in the authenticated user's household")
    fun createProfile(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @Valid @RequestBody request: CreateProfileRequest
    ): ResponseEntity<ProfileResponse> {
        val profile = profileService.createProfile(request, user.householdId)
        return ResponseEntity.status(HttpStatus.CREATED).body(profile)
    }

    @GetMapping
    @Operation(summary = "List household profiles with embedding and measurement counts")
    fun listProfiles(
        @AuthenticationPrincipal user: AuthenticatedUser
    ): ResponseEntity<List<ProfileResponse>> =
        ResponseEntity.ok(profileService.listProfiles(user.householdId))

    @GetMapping("/{id}")
    @Operation(summary = "Get a household profile by ID")
    fun getProfile(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable id: UUID
    ): ResponseEntity<ProfileResponse> =
        ResponseEntity.ok(profileService.getProfile(id, user.householdId))

    @PutMapping("/{id}")
    @Operation(summary = "Update a household profile's display name")
    fun updateProfile(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable id: UUID,
        @Valid @RequestBody request: UpdateProfileRequest
    ): ResponseEntity<ProfileResponse> =
        ResponseEntity.ok(profileService.updateProfile(id, request, user.householdId))

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete a household profile and cascade associated embeddings and measurements")
    fun deleteProfile(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable id: UUID
    ): ResponseEntity<Void> {
        profileService.deleteProfile(id, user.householdId)
        return ResponseEntity.noContent().build()
    }
}
