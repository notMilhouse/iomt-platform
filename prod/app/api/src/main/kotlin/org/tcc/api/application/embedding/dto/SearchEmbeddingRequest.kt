package org.tcc.api.application.embedding.dto

import jakarta.validation.constraints.Size
import org.tcc.api.domain.embedding.Embedding

data class SearchEmbeddingRequest(
    @field:Size(
        min = Embedding.VECTOR_DIMENSION,
        max = Embedding.VECTOR_DIMENSION,
        message = "Feature vector must contain exactly 512 elements"
    )
    val featureVector: FloatArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as SearchEmbeddingRequest
        return featureVector.contentEquals(other.featureVector)
    }

    override fun hashCode(): Int = featureVector.contentHashCode()
}
