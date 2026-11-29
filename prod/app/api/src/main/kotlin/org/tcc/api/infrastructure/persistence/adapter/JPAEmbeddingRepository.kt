package org.tcc.api.infrastructure.persistence.adapter

import org.springframework.stereotype.Component
import org.tcc.api.domain.embedding.Embedding
import org.tcc.api.domain.embedding.EmbeddingMatch
import org.tcc.api.domain.embedding.EmbeddingRepository
import org.tcc.api.infrastructure.persistence.entity.EmbeddingJPAEntity
import org.tcc.api.infrastructure.persistence.jpa.SpringDataEmbeddingRepository
import org.tcc.api.infrastructure.persistence.jpa.SpringDataProfileRepository
import java.util.UUID

@Component
class JPAEmbeddingRepository(
    private val springDataRepository: SpringDataEmbeddingRepository,
    private val profileRepository: SpringDataProfileRepository
) : EmbeddingRepository {

    override fun save(embedding: Embedding): Embedding {
        val profileEntity = profileRepository.findById(embedding.profileId)
            .orElseThrow { NoSuchElementException("Profile not found with id: ${embedding.profileId}") }

        val entity = EmbeddingJPAEntity(
            id = null,
            embedding = embedding.featureVector,
            profile = profileEntity
        )

        val savedEntity = springDataRepository.save(entity)
        return savedEntity.toDomain()
    }

    override fun findById(id: UUID): Embedding? {
        return springDataRepository.findById(id)
            .map { it.toDomain() }
            .orElse(null)
    }

    override fun findByProfileId(profileId: UUID): List<Embedding> {
        return springDataRepository.findByProfileId(profileId)
            .map { it.toDomain() }
    }

    override fun findAll(): List<Embedding> {
        return springDataRepository.findAll().map { it.toDomain() }
    }

    override fun deleteById(id: UUID): Boolean {
        return if (springDataRepository.existsById(id)) {
            springDataRepository.deleteById(id)
            true
        } else {
            false
        }
    }

    override fun findBestMatch(featureVector: FloatArray, maxDistance: Double): EmbeddingMatch? {
        Embedding.validateVector(featureVector)
        val match = springDataRepository.findBestMatchWithinDistance(
            queryVector = featureVector.toPgVectorLiteral(),
            maxDistance = maxDistance
        ) ?: return null

        return EmbeddingMatch(
            profileId = match.getProfileId(),
            distance = match.getDistance()
        )
    }

    override fun findNearest(featureVector: FloatArray): EmbeddingMatch? {
        Embedding.validateVector(featureVector)
        val match = springDataRepository.findNearest(
            queryVector = featureVector.toPgVectorLiteral()
        ) ?: return null

        return EmbeddingMatch(
            profileId = match.getProfileId(),
            distance = match.getDistance()
        )
    }

    private fun FloatArray.toPgVectorLiteral(): String =
        joinToString(separator = ",", prefix = "[", postfix = "]")

    private fun EmbeddingJPAEntity.toDomain() = Embedding(
        id = requireNotNull(this.id) { "Persisted embedding entity has null id" },
        profileId = requireNotNull(this.profile.id) { "Associated profile has null id" },
        featureVector = this.embedding
    )
}
