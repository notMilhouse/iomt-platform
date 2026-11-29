package org.tcc.api.application.embedding

import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.tcc.api.application.embedding.dto.CreateEmbeddingRequest
import org.tcc.api.application.embedding.dto.EmbeddingMatchResponse
import org.tcc.api.application.embedding.dto.EmbeddingResponse
import org.tcc.api.application.embedding.dto.SearchEmbeddingRequest
import org.tcc.api.domain.embedding.Embedding
import org.tcc.api.domain.embedding.EmbeddingExtractor
import org.tcc.api.domain.embedding.EmbeddingMatch
import org.tcc.api.domain.embedding.EmbeddingRepository
import org.tcc.api.domain.profile.ProfileRepository
import java.util.UUID

@Service
@Transactional
class EmbeddingService(
    private val embeddingRepository: EmbeddingRepository,
    private val profileRepository: ProfileRepository,
    private val embeddingExtractor: EmbeddingExtractor,
    @Value("\${app.biometrics.max-cosine-distance:0.45}")
    private val maxCosineDistance: Double
) {

    fun createEmbedding(request: CreateEmbeddingRequest): EmbeddingResponse {
        val profileId = request.profileId

        profileRepository.findById(profileId)
            ?: throw NoSuchElementException("Profile not found with id: $profileId")

        require(!request.image.isEmpty) { "Image file must not be empty" }

        val vector = embeddingExtractor.extract(
            imageBytes = request.image.bytes,
            filename = request.image.originalFilename?.takeIf { it.isNotBlank() } ?: "upload.jpg",
            contentType = request.image.contentType
        )

        val embedding = Embedding(
            profileId = profileId,
            featureVector = vector
        )

        val savedEmbedding = embeddingRepository.save(embedding)
        return savedEmbedding.toResponse()
    }

    @Transactional(readOnly = true)
    fun searchByEmbedding(request: SearchEmbeddingRequest): EmbeddingMatchResponse? {
        return findBestMatch(request.featureVector)?.let { match ->
            EmbeddingMatchResponse(
                profileId = match.profileId,
                distance = match.distance
            )
        }
    }

    @Transactional(readOnly = true)
    fun findBestMatch(featureVector: FloatArray): EmbeddingMatch? {
        Embedding.validateVector(featureVector)
        return embeddingRepository.findBestMatch(featureVector, maxCosineDistance)
    }

    @Transactional(readOnly = true)
    fun findNearestDistance(featureVector: FloatArray): Double? {
        Embedding.validateVector(featureVector)
        return embeddingRepository.findNearest(featureVector)?.distance
    }

    @Transactional(readOnly = true)
    fun getEmbeddingById(id: UUID): EmbeddingResponse? {
        return embeddingRepository.findById(id)?.toResponse()
    }

    @Transactional(readOnly = true)
    fun getEmbeddingsByProfileId(profileId: UUID): List<EmbeddingResponse> {
        return embeddingRepository.findByProfileId(profileId)
            .map { it.toResponse() }
    }

    @Transactional(readOnly = true)
    fun getAllEmbeddings(): List<EmbeddingResponse> {
        return embeddingRepository.findAll().map { it.toResponse() }
    }

    fun deleteById(id: UUID): Boolean {
        return embeddingRepository.deleteById(id)
    }

    private fun Embedding.toResponse() = EmbeddingResponse(
        id = this.id,
        profileId = this.profileId
    )
}
