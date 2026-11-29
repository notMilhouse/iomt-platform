package org.tcc.api.infrastructure.persistence.adapter

import org.springframework.stereotype.Component
import org.tcc.api.domain.embedding.Embedding
import org.tcc.api.domain.embedding.EmbeddingMatch
import org.tcc.api.domain.embedding.EmbeddingRepository
import org.tcc.api.infrastructure.persistence.entity.EmbeddingJPAEntity
import org.tcc.api.infrastructure.persistence.jpa.SpringDataEmbeddingRepository
import java.util.UUID

@Component
class JPAEmbeddingRepository(
    private val springDataRepository: SpringDataEmbeddingRepository
) : EmbeddingRepository {

    override fun save(embedding: Embedding): Embedding {
        val saved = springDataRepository.save(EmbeddingJPAEntity.fromDomain(embedding))
        return saved.toDomain()
    }

    override fun findById(id: UUID): Embedding? =
        springDataRepository.findById(id).map { it.toDomain() }.orElse(null)

    override fun findByProfileId(profileId: UUID): List<Embedding> =
        springDataRepository.findByProfileIdOrderByCreatedAtDesc(profileId).map { it.toDomain() }

    override fun findClosestMatch(
        queryVector: FloatArray,
        modelVersion: String,
        maxDistance: Double,
        householdId: UUID?
    ): EmbeddingMatch? {
        val literal = queryVector.toPgVectorLiteral()
        val match = if (householdId != null) {
            springDataRepository.findClosestMatchInHousehold(literal, modelVersion, maxDistance, householdId)
        } else {
            springDataRepository.findClosestMatch(literal, modelVersion, maxDistance)
        } ?: return null

        return EmbeddingMatch(
            profileId = match.getProfileId(),
            profileName = match.getProfileName(),
            cosineDistance = match.getCosineDistance().toFloat()
        )
    }

    override fun findBestDistance(
        queryVector: FloatArray,
        modelVersion: String,
        householdId: UUID?
    ): Float? = findBestCandidate(queryVector, modelVersion, householdId)?.cosineDistance

    override fun findBestCandidate(
        queryVector: FloatArray,
        modelVersion: String,
        householdId: UUID?
    ): EmbeddingMatch? {
        val literal = queryVector.toPgVectorLiteral()
        val match = if (householdId != null) {
            springDataRepository.findBestCandidateInHousehold(literal, modelVersion, householdId)
        } else {
            springDataRepository.findBestCandidate(literal, modelVersion)
        } ?: return null

        return EmbeddingMatch(
            profileId = match.getProfileId(),
            profileName = match.getProfileName(),
            cosineDistance = match.getCosineDistance().toFloat()
        )
    }

    override fun existsById(id: UUID): Boolean =
        springDataRepository.existsById(id)

    override fun deleteById(id: UUID) {
        springDataRepository.deleteById(id)
    }

    companion object {
        fun FloatArray.toPgVectorLiteral(): String =
            joinToString(prefix = "[", postfix = "]", separator = ",")
    }
}
