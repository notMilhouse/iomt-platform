package org.tcc.api.domain.embedding

import java.util.UUID

interface EmbeddingRepository {
    fun save(embedding: Embedding): Embedding
    fun findById(id: UUID): Embedding?
    fun findByProfileId(profileId: UUID): List<Embedding>
    fun findClosestMatch(
        queryVector: FloatArray,
        modelVersion: String,
        maxDistance: Double
    ): EmbeddingMatch?
    fun findBestDistance(
        queryVector: FloatArray,
        modelVersion: String
    ): Float?
    fun existsById(id: UUID): Boolean
    fun deleteById(id: UUID)
}
