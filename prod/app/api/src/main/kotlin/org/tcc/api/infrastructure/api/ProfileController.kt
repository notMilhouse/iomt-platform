package org.tcc.api.infrastructure.api

import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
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
import java.util.UUID

@RestController
@RequestMapping("/api/profiles")
class ProfileController(
    private val profileService: ProfileService
) {

    @PostMapping
    fun createProfile(@Valid @RequestBody request: CreateProfileRequest): ResponseEntity<ProfileResponse> {
        val profile = profileService.createProfile(request)
        return ResponseEntity.status(HttpStatus.CREATED).body(profile)
    }

    @GetMapping
    fun getAllProfiles(): ResponseEntity<List<ProfileResponse>> {
        return ResponseEntity.ok(profileService.getAllProfiles())
    }

    @GetMapping("/{id}")
    fun getProfileById(@PathVariable id: UUID): ResponseEntity<ProfileResponse> {
        val profile = profileService.getProfileById(id)
        return profile?.let { ResponseEntity.ok(it) }
            ?: ResponseEntity.notFound().build()
    }

    @PutMapping("/{id}")
    fun updateProfile(
        @PathVariable id: UUID,
        @Valid @RequestBody request: UpdateProfileRequest
    ): ResponseEntity<ProfileResponse> {
        val profile = profileService.updateProfile(id, request)
        return profile?.let { ResponseEntity.ok(it) }
            ?: ResponseEntity.notFound().build()
    }

    @DeleteMapping("/{id}")
    fun deleteProfile(@PathVariable id: UUID): ResponseEntity<Void> {
        return if (profileService.deleteProfile(id)) {
            ResponseEntity.noContent().build()
        } else {
            ResponseEntity.notFound().build()
        }
    }
}
