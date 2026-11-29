package org.tcc.api.application.profile

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.tcc.api.application.profile.dto.CreateProfileRequest
import org.tcc.api.application.profile.dto.ProfileResponse
import org.tcc.api.application.profile.dto.UpdateProfileRequest
import org.tcc.api.domain.exception.ResourceNotFoundException
import org.tcc.api.domain.profile.Profile
import org.tcc.api.domain.profile.ProfileRepository
import java.util.UUID

@Service
class ProfileService(
    private val profileRepository: ProfileRepository
) {

    @Transactional
    fun createProfile(request: CreateProfileRequest): ProfileResponse {
        val profile = Profile.create(request.name)
        val saved = profileRepository.save(profile)
        return ProfileResponse.fromNew(saved)
    }

    @Transactional(readOnly = true)
    fun getProfile(id: UUID): ProfileResponse {
        val summary = profileRepository.findSummaryById(id)
            ?: throw ResourceNotFoundException("Profile not found with id: $id")
        return ProfileResponse.from(summary)
    }

    @Transactional(readOnly = true)
    fun listProfiles(): List<ProfileResponse> =
        profileRepository.findAllSummaries().map(ProfileResponse::from)

    @Transactional
    fun updateProfile(id: UUID, request: UpdateProfileRequest): ProfileResponse {
        val existing = profileRepository.findById(id)
            ?: throw ResourceNotFoundException("Profile not found with id: $id")

        val updated = existing.rename(request.name)
        profileRepository.save(updated)

        val summary = profileRepository.findSummaryById(id)
            ?: return ProfileResponse.fromNew(updated)
        return ProfileResponse.from(summary)
    }

    @Transactional
    fun deleteProfile(id: UUID) {
        if (!profileRepository.existsById(id)) {
            throw ResourceNotFoundException("Profile not found with id: $id")
        }
        profileRepository.deleteById(id)
    }
}
