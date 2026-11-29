package org.tcc.api.application.embedding

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.multipart.MultipartFile
import org.tcc.api.application.embedding.dto.EmbeddingMatchResponse
import org.tcc.api.application.embedding.dto.EmbeddingResponse
import org.tcc.api.application.embedding.dto.SearchEmbeddingRequest
import org.tcc.api.domain.auth.Household
import org.tcc.api.domain.embedding.Embedding
import org.tcc.api.domain.embedding.EmbeddingExtractorPort
import org.tcc.api.domain.embedding.EmbeddingRepository
import org.tcc.api.domain.exception.PayloadTooLargeException
import org.tcc.api.domain.exception.ResourceNotFoundException
import org.tcc.api.domain.profile.ProfileRepository
import org.tcc.api.infrastructure.config.BiometricsProperties
import org.tcc.api.infrastructure.metrics.HubMetrics
import java.util.UUID

@Service
class EmbeddingService(
    private val embeddingRepository: EmbeddingRepository,
    private val profileRepository: ProfileRepository,
    private val embeddingExtractorPort: EmbeddingExtractorPort,
    private val biometricsProperties: BiometricsProperties,
    private val hubMetrics: HubMetrics
) {

    @Transactional
    fun enrollFromImage(
        profileId: UUID,
        file: MultipartFile,
        householdId: UUID = Household.DEFAULT_HOUSEHOLD_ID
    ): EmbeddingResponse {
        if (!profileRepository.existsByIdAndHouseholdId(profileId, householdId)) {
            throw ResourceNotFoundException("Profile not found with id: $profileId")
        }

        validateUpload(file)

        val extracted = embeddingExtractorPort.extract(
            imageBytes = file.bytes,
            filename = file.originalFilename ?: "photo.jpg",
            contentType = file.contentType ?: "application/octet-stream"
        )

        Embedding.validateVector(extracted.embedding, biometricsProperties.embeddingDimension)

        val embedding = Embedding.create(
            profileId = profileId,
            featureVector = extracted.embedding,
            modelVersion = extracted.modelVersion,
            detectionConfidence = extracted.detectionConfidence
        )

        val saved = embeddingRepository.save(embedding)
        return EmbeddingResponse.from(saved)
    }

    @Transactional(readOnly = true)
    fun listByProfile(
        profileId: UUID,
        householdId: UUID = Household.DEFAULT_HOUSEHOLD_ID
    ): List<EmbeddingResponse> {
        if (!profileRepository.existsByIdAndHouseholdId(profileId, householdId)) {
            throw ResourceNotFoundException("Profile not found with id: $profileId")
        }
        return embeddingRepository.findByProfileId(profileId).map(EmbeddingResponse::from)
    }

    @Transactional(readOnly = true)
    fun searchByVector(
        request: SearchEmbeddingRequest,
        householdId: UUID = Household.DEFAULT_HOUSEHOLD_ID
    ): EmbeddingMatchResponse {
        val vector = request.embedding.toFloatArray()
        Embedding.validateVector(vector, biometricsProperties.embeddingDimension)

        val modelVersion = request.modelVersion?.trim()?.takeIf { it.isNotEmpty() }
            ?: biometricsProperties.activeModelVersion
        val maxDistance = request.maxDistance ?: biometricsProperties.maxCosineDistance

        val match = hubMetrics.timeVectorSearch {
            embeddingRepository.findClosestMatch(vector, modelVersion, maxDistance, householdId)
        } ?: throw ResourceNotFoundException(
            "No enrolled profile matched within cosine distance threshold $maxDistance."
        )

        return EmbeddingMatchResponse.from(match)
    }

    @Transactional
    fun deleteEmbedding(
        id: UUID,
        householdId: UUID = Household.DEFAULT_HOUSEHOLD_ID
    ) {
        val embedding = embeddingRepository.findById(id)
            ?: throw ResourceNotFoundException("Embedding not found with id: $id")
        if (!profileRepository.existsByIdAndHouseholdId(embedding.profileId, householdId)) {
            throw ResourceNotFoundException("Embedding not found with id: $id")
        }
        embeddingRepository.deleteById(id)
    }

    private fun validateUpload(file: MultipartFile) {
        if (file.isEmpty) {
            throw IllegalArgumentException("Uploaded image file must not be empty.")
        }
        if (file.size > MAX_IMAGE_BYTES) {
            throw PayloadTooLargeException("Uploaded image file exceeds maximum size of 10 MB.")
        }
        val normalizedContentType = file.contentType?.substringBefore(';')?.trim()?.lowercase()
        if (normalizedContentType == null || normalizedContentType !in ALLOWED_MIME_TYPES) {
            throw IllegalArgumentException(
                "Unsupported image format '${file.contentType}'. Allowed types: image/jpeg, image/png, image/webp."
            )
        }
    }

    companion object {
        const val MAX_IMAGE_BYTES = 10L * 1024L * 1024L
        val ALLOWED_MIME_TYPES = setOf("image/jpeg", "image/png", "image/webp")
    }
}
