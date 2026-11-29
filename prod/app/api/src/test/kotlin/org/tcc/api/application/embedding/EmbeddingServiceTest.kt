package org.tcc.api.application.embedding

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockMultipartFile
import org.tcc.api.application.embedding.dto.SearchEmbeddingRequest
import org.tcc.api.domain.DomainModelsTest
import org.tcc.api.domain.auth.Household
import org.tcc.api.domain.embedding.Embedding
import org.tcc.api.domain.embedding.EmbeddingExtractorPort
import org.tcc.api.domain.embedding.EmbeddingMatch
import org.tcc.api.domain.embedding.EmbeddingRepository
import org.tcc.api.domain.embedding.ExtractedEmbedding
import org.tcc.api.domain.exception.FaceExtractionException
import org.tcc.api.domain.exception.ResourceNotFoundException
import org.tcc.api.domain.profile.ProfileRepository
import org.tcc.api.infrastructure.config.BiometricsProperties
import org.tcc.api.infrastructure.metrics.HubMetrics
import java.util.UUID

class EmbeddingServiceTest {

    private val householdId = Household.DEFAULT_HOUSEHOLD_ID
    private val embeddingRepository: EmbeddingRepository = mockk()
    private val profileRepository: ProfileRepository = mockk()
    private val extractorPort: EmbeddingExtractorPort = mockk()
    private val biometricsProperties = BiometricsProperties(
        maxCosineDistance = 0.45,
        activeModelVersion = "buffalo_s:w600k_mbf:v1",
        embeddingDimension = 512
    )
    private val hubMetrics = HubMetrics(SimpleMeterRegistry())
    private val service = EmbeddingService(
        embeddingRepository = embeddingRepository,
        profileRepository = profileRepository,
        embeddingExtractorPort = extractorPort,
        biometricsProperties = biometricsProperties,
        hubMetrics = hubMetrics
    )

    @Test
    fun `enrollFromImage extracts vector and persists embedding metadata`() {
        val profileId = UUID.randomUUID()
        val file = MockMultipartFile("file", "face.jpg", "image/jpeg", byteArrayOf(1, 2, 3, 4))
        val vector = DomainModelsTest.normalizedVector(512, 3)

        every { profileRepository.existsByIdAndHouseholdId(profileId, householdId) } returns true
        every { extractorPort.extract(any(), "face.jpg", "image/jpeg") } returns ExtractedEmbedding(
            embedding = vector,
            dimension = 512,
            modelVersion = "buffalo_s:w600k_mbf:v1",
            detectionConfidence = 0.94f
        )
        every { embeddingRepository.save(any()) } answers { firstArg() }

        val response = service.enrollFromImage(profileId, file, householdId)

        assertEquals(profileId, response.profileId)
        assertEquals("buffalo_s:w600k_mbf:v1", response.modelVersion)
        assertEquals(0.94f, response.detectionConfidence)
        verify(exactly = 1) { embeddingRepository.save(any()) }
    }

    @Test
    fun `enrollFromImage rejects unknown profile, empty file, and unsupported MIME type`() {
        val profileId = UUID.randomUUID()
        val validFile = MockMultipartFile("file", "face.jpg", "image/jpeg", byteArrayOf(1, 2, 3))

        every { profileRepository.existsByIdAndHouseholdId(profileId, householdId) } returns false
        assertThrows(ResourceNotFoundException::class.java) {
            service.enrollFromImage(profileId, validFile, householdId)
        }

        every { profileRepository.existsByIdAndHouseholdId(profileId, householdId) } returns true
        val emptyFile = MockMultipartFile("file", "empty.jpg", "image/jpeg", ByteArray(0))
        assertThrows(IllegalArgumentException::class.java) {
            service.enrollFromImage(profileId, emptyFile, householdId)
        }

        val pdfFile = MockMultipartFile("file", "doc.pdf", "application/pdf", byteArrayOf(1, 2, 3))
        assertThrows(IllegalArgumentException::class.java) {
            service.enrollFromImage(profileId, pdfFile, householdId)
        }
    }

    @Test
    fun `enrollFromImage propagates FaceExtractionException from inference port`() {
        val profileId = UUID.randomUUID()
        val file = MockMultipartFile("file", "noface.png", "image/png", byteArrayOf(1, 2, 3))

        every { profileRepository.existsByIdAndHouseholdId(profileId, householdId) } returns true
        every { extractorPort.extract(any(), any(), any()) } throws FaceExtractionException(
            "NO_FACE_DETECTED",
            "No face detected."
        )

        val ex = assertThrows(FaceExtractionException::class.java) {
            service.enrollFromImage(profileId, file, householdId)
        }
        assertEquals("NO_FACE_DETECTED", ex.errorCode)
    }

    @Test
    fun `searchByVector returns match scoped to household or throws ResourceNotFoundException`() {
        val vector = DomainModelsTest.normalizedVector(512, 5).toList()
        val profileId = UUID.randomUUID()
        every {
            embeddingRepository.findClosestMatch(any(), "buffalo_s:w600k_mbf:v1", 0.45, householdId)
        } returns EmbeddingMatch(profileId, "Gabriel", 0.19f)

        val match = service.searchByVector(SearchEmbeddingRequest(embedding = vector), householdId)
        assertEquals(profileId, match.profileId)
        assertEquals("Gabriel", match.profileName)
        assertEquals(0.19f, match.cosineDistance)

        every {
            embeddingRepository.findClosestMatch(any(), "buffalo_s:w600k_mbf:v1", 0.45, householdId)
        } returns null
        assertThrows(ResourceNotFoundException::class.java) {
            service.searchByVector(SearchEmbeddingRequest(embedding = vector), householdId)
        }
    }

    @Test
    fun `deleteEmbedding verifies household ownership before deleting`() {
        val id = UUID.randomUUID()
        val profileId = UUID.randomUUID()
        val embedding = Embedding.create(profileId, DomainModelsTest.normalizedVector(512, 1), "buffalo_s:w600k_mbf:v1", 0.9f)
            .copy(id = id)

        every { embeddingRepository.findById(id) } returns embedding
        every { profileRepository.existsByIdAndHouseholdId(profileId, householdId) } returns true
        every { embeddingRepository.deleteById(id) } just runs
        service.deleteEmbedding(id, householdId)
        verify(exactly = 1) { embeddingRepository.deleteById(id) }

        val missing = UUID.randomUUID()
        every { embeddingRepository.findById(missing) } returns null
        assertThrows(ResourceNotFoundException::class.java) {
            service.deleteEmbedding(missing, householdId)
        }
    }
}
