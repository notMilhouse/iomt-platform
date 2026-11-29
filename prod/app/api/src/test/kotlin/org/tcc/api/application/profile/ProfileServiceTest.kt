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
import org.tcc.api.domain.exception.ResourceNotFoundException
import org.tcc.api.domain.profile.Profile
import org.tcc.api.domain.profile.ProfileRepository
import org.tcc.api.domain.profile.ProfileSummary
import java.time.Instant
import java.util.UUID

class ProfileServiceTest {

    private val profileRepository: ProfileRepository = mockk()
    private val service = ProfileService(profileRepository)

    @Test
    fun `createProfile persists trimmed name and returns zero counts`() {
        every { profileRepository.save(any()) } answers { firstArg() }

        val response = service.createProfile(CreateProfileRequest("  Gabriel  "))

        assertEquals("Gabriel", response.name)
        assertEquals(0L, response.embeddingCount)
        assertEquals(0L, response.measurementCount)
        verify(exactly = 1) { profileRepository.save(any()) }
    }

    @Test
    fun `listProfiles returns summaries with embedding and measurement counts`() {
        val now = Instant.now()
        val profile = Profile(UUID.randomUUID(), "Alice", now, now)
        every { profileRepository.findAllSummaries() } returns listOf(
            ProfileSummary(profile, embeddingCount = 3, measurementCount = 12)
        )

        val result = service.listProfiles()

        assertEquals(1, result.size)
        assertEquals("Alice", result[0].name)
        assertEquals(3L, result[0].embeddingCount)
        assertEquals(12L, result[0].measurementCount)
    }

    @Test
    fun `getProfile throws ResourceNotFoundException when missing`() {
        val id = UUID.randomUUID()
        every { profileRepository.findSummaryById(id) } returns null

        assertThrows(ResourceNotFoundException::class.java) {
            service.getProfile(id)
        }
    }

    @Test
    fun `updateProfile renames existing profile and returns updated summary`() {
        val now = Instant.parse("2026-11-28T10:00:00Z")
        val id = UUID.randomUUID()
        val existing = Profile(id, "Old Name", now, now)
        val updated = existing.rename("New Name", now.plusSeconds(60))

        every { profileRepository.findById(id) } returns existing
        every { profileRepository.save(any()) } returns updated
        every { profileRepository.findSummaryById(id) } returns ProfileSummary(updated, 2, 5)

        val result = service.updateProfile(id, UpdateProfileRequest("New Name"))

        assertEquals("New Name", result.name)
        assertEquals(2L, result.embeddingCount)
        assertEquals(5L, result.measurementCount)
    }

    @Test
    fun `deleteProfile verifies existence before deletion`() {
        val id = UUID.randomUUID()
        every { profileRepository.existsById(id) } returns true
        every { profileRepository.deleteById(id) } just runs

        service.deleteProfile(id)
        verify(exactly = 1) { profileRepository.deleteById(id) }

        val missingId = UUID.randomUUID()
        every { profileRepository.existsById(missingId) } returns false
        assertThrows(ResourceNotFoundException::class.java) {
            service.deleteProfile(missingId)
        }
    }
}
