package org.tcc.api.application.profile

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.tcc.api.application.profile.dto.CreateProfileRequest
import org.tcc.api.application.profile.dto.ProfileResponse
import org.tcc.api.application.profile.dto.UpdateProfileRequest
import org.tcc.api.domain.auth.Household
import org.tcc.api.domain.exception.ResourceNotFoundException
import org.tcc.api.domain.profile.Profile
import org.tcc.api.domain.profile.ProfileRepository
import java.util.UUID

@Service
class ProfileService(
    private val profileRepository: ProfileRepository
) {

    @Transactional
    fun createProfile(
        request: CreateProfileRequest,
        householdId: UUID = Household.DEFAULT_HOUSEHOLD_ID
    ): ProfileResponse {
        val profile = Profile.create(rawName = request.name, householdId = householdId)
        val saved = profileRepository.save(profile)
        return ProfileResponse.fromNew(saved)
    }

    @Transactional(readOnly = true)
    fun getProfile(
        id: UUID,
        householdId: UUID = Household.DEFAULT_HOUSEHOLD_ID
    ): ProfileResponse {
        val summary = profileRepository.findSummaryByIdAndHouseholdId(id, householdId)
            ?: throw ResourceNotFoundException("Profile not found with id: $id")
        return ProfileResponse.from(summary)
    }

    @Transactional(readOnly = true)
    fun listProfiles(householdId: UUID = Household.DEFAULT_HOUSEHOLD_ID): List<ProfileResponse> =
        profileRepository.findAllSummariesByHouseholdId(householdId).map(ProfileResponse::from)

    @Transactional
    fun updateProfile(
        id: UUID,
        request: UpdateProfileRequest,
        householdId: UUID = Household.DEFAULT_HOUSEHOLD_ID
    ): ProfileResponse {
        val existing = profileRepository.findByIdAndHouseholdId(id, householdId)
            ?: throw ResourceNotFoundException("Profile not found with id: $id")

        val updated = existing.rename(request.name)
        profileRepository.save(updated)

        val summary = profileRepository.findSummaryByIdAndHouseholdId(id, householdId)
            ?: return ProfileResponse.fromNew(updated)
        return ProfileResponse.from(summary)
    }

    @Transactional
    fun deleteProfile(
        id: UUID,
        householdId: UUID = Household.DEFAULT_HOUSEHOLD_ID
    ) {
        if (!profileRepository.existsByIdAndHouseholdId(id, householdId)) {
            throw ResourceNotFoundException("Profile not found with id: $id")
        }
        profileRepository.deleteById(id)
    }
}
