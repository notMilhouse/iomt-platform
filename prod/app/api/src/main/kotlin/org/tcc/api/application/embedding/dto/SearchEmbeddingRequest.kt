package org.tcc.api.application.embedding.dto

import jakarta.validation.constraints.DecimalMax
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.Size
import org.tcc.api.domain.embedding.EmbeddingMatch
import java.util.UUID

data class SearchEmbeddingRequest(
    @field:NotEmpty(message = "Embedding vector must not be empty.")
    @field:Size(min = 512, max = 512, message = "Embedding vector must contain exactly 512 float values.")
    val embedding: List<Float>,

    @field:Size(max = 64, message = "Model version must not exceed 64 characters.")
    val modelVersion: String? = null,

    @field:DecimalMin(value = "0.0", message = "maxDistance must be at least 0.0.")
    @field:DecimalMax(value = "2.0", message = "maxDistance must not exceed 2.0.")
    val maxDistance: Double? = null
)

data class EmbeddingMatchResponse(
    val profileId: UUID,
    val profileName: String,
    val cosineDistance: Float
) {
    companion object {
        fun from(match: EmbeddingMatch): EmbeddingMatchResponse = EmbeddingMatchResponse(
            profileId = match.profileId,
            profileName = match.profileName,
            cosineDistance = match.cosineDistance
        )
    }
}
