package org.tcc.api.domain.embedding

import java.util.UUID

data class EmbeddingMatch(
    val profileId: UUID,
    val profileName: String,
    val cosineDistance: Float
)

data class ExtractedEmbedding(
    val embedding: FloatArray,
    val dimension: Int,
    val modelVersion: String,
    val detectionConfidence: Float
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ExtractedEmbedding) return false
        return embedding.contentEquals(other.embedding) &&
            dimension == other.dimension &&
            modelVersion == other.modelVersion &&
            detectionConfidence == other.detectionConfidence
    }

    override fun hashCode(): Int {
        var result = embedding.contentHashCode()
        result = 31 * result + dimension
        result = 31 * result + modelVersion.hashCode()
        result = 31 * result + detectionConfidence.hashCode()
        return result
    }
}
