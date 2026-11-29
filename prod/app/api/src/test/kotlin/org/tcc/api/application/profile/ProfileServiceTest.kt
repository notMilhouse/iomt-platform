package org.tcc.api.application.profile

import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.tcc.api.application.profile.dto.CreateProfileRequest
import org.tcc.api.application.profile.dto.UpdateProfileRequest
import org.tcc.api.domain.auth.Household
import org.tcc.api.domain.exception.ResourceNotFoundException
import org.tcc.api.domain.profile.Profile
import org.tcc.api.domain.profile.ProfileRepository
import org.tcc.api.domain.profile.ProfileSummary
import java.time.Instant
import java.util.UUID

class ProfileServiceTest {

    private val householdId = Household.DEFAULT_HOUSEHOLD_ID
    private val profileRepository: ProfileRepository = mockk()
    private val service = ProfileService(profileRepository)

    @Test
    fun `createProfile persists trimmed name in household and returns zero counts`() {
        every { profileRepository.save(any()) } answers { firstArg() }

        val response = service.createProfile(CreateProfileRequest("  Gabriel  "), householdId)

        assertEquals("Gabriel", response.name)
        assertEquals(0L, response.embeddingCount)
        assertEquals(0L, response.measurementCount)
        verify(exactly = 1) { profileRepository.save(match { it.householdId == householdId }) }
    }

    @Test
    fun `listProfiles returns household summaries with embedding and measurement counts`() {
        val now = Instant.now()
        val profile = Profile(UUID.randomUUID(), "Alice", now, now, householdId)
        every { profileRepository.findAllSummariesByHouseholdId(householdId) } returns listOf(
            ProfileSummary(profile, embeddingCount = 3, measurementCount = 12)
        )

        val result = service.listProfiles(householdId)

        assertEquals(1, result.size)
        assertEquals("Alice", result[0].name)
        assertEquals(3L, result[0].embeddingCount)
        assertEquals(12L, result[0].measurementCount)
    }

    @Test
    fun `getProfile throws ResourceNotFoundException when missing in household`() {
        val id = UUID.randomUUID()
        every { profileRepository.findSummaryByIdAndHouseholdId(id, householdId) } returns null

        assertThrows(ResourceNotFoundException::class.java) {
            service.getProfile(id, householdId)
        }
    }

    @Test
    fun `updateProfile renames existing profile and returns updated summary`() {
        val now = Instant.parse("2026-11-28T10:00:00Z")
        val id = UUID.randomUUID()
        val existing = Profile(id, "Old Name", now, now, householdId)
        val updated = existing.rename("New Name", now.plusSeconds(60))

        every { profileRepository.findByIdAndHouseholdId(id, householdId) } returns existing
        every { profileRepository.save(any()) } returns updated
        every { profileRepository.findSummaryByIdAndHouseholdId(id, householdId) } returns ProfileSummary(updated, 2, 5)

        val result = service.updateProfile(id, UpdateProfileRequest("New Name"), householdId)

        assertEquals("New Name", result.name)
        assertEquals(2L, result.embeddingCount)
        assertEquals(5L, result.measurementCount)
    }

    @Test
    fun `deleteProfile verifies household membership before deletion`() {
        val id = UUID.randomUUID()
        every { profileRepository.existsByIdAndHouseholdId(id, householdId) } returns true
        every { profileRepository.deleteById(id) } just runs

        service.deleteProfile(id, householdId)
        verify(exactly = 1) { profileRepository.deleteById(id) }

        val missingId = UUID.randomUUID()
        every { profileRepository.existsByIdAndHouseholdId(missingId, householdId) } returns false
        assertThrows(ResourceNotFoundException::class.java) {
            service.deleteProfile(missingId, householdId)
        }
    }
}
