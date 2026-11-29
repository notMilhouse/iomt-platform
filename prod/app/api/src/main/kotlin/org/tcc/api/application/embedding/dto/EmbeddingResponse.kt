package org.tcc.api.application.embedding.dto

import org.tcc.api.domain.embedding.Embedding
import java.time.Instant
import java.util.UUID

data class EmbeddingResponse(
    val id: UUID,
    val profileId: UUID,
    val modelVersion: String,
    val detectionConfidence: Float?,
    val createdAt: Instant
) {
    companion object {
        fun from(embedding: Embedding): EmbeddingResponse = EmbeddingResponse(
            id = embedding.id,
            profileId = embedding.profileId,
            modelVersion = embedding.modelVersion,
            detectionConfidence = embedding.detectionConfidence,
            createdAt = embedding.createdAt
        )
    }
}
