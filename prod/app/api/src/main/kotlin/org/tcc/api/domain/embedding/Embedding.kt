package org.tcc.api.domain.embedding

import java.time.Instant
import java.util.UUID
import kotlin.math.sqrt

data class Embedding(
    val id: UUID,
    val profileId: UUID,
    val featureVector: FloatArray,
    val modelVersion: String,
    val detectionConfidence: Float?,
    val createdAt: Instant
) {
    init {
        validateVector(featureVector, DEFAULT_DIMENSION)
        require(modelVersion.isNotBlank()) { "Model version must not be blank." }
        require(modelVersion.length <= MAX_MODEL_VERSION_LENGTH) {
            "Model version must not exceed $MAX_MODEL_VERSION_LENGTH characters."
        }
        if (detectionConfidence != null) {
            require(detectionConfidence.isFinite() && detectionConfidence in 0.0f..1.0f) {
                "Detection confidence must be between 0.0 and 1.0."
            }
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Embedding) return false
        return id == other.id &&
            profileId == other.profileId &&
            featureVector.contentEquals(other.featureVector) &&
            modelVersion == other.modelVersion &&
            detectionConfidence == other.detectionConfidence &&
            createdAt == other.createdAt
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + profileId.hashCode()
        result = 31 * result + featureVector.contentHashCode()
        result = 31 * result + modelVersion.hashCode()
        result = 31 * result + (detectionConfidence?.hashCode() ?: 0)
        result = 31 * result + createdAt.hashCode()
        return result
    }

    companion object {
        const val DEFAULT_DIMENSION = 512
        const val MAX_MODEL_VERSION_LENGTH = 64

        fun create(
            profileId: UUID,
            featureVector: FloatArray,
            modelVersion: String,
            detectionConfidence: Float?,
            createdAt: Instant = Instant.now()
        ): Embedding = Embedding(
            id = UUID.randomUUID(),
            profileId = profileId,
            featureVector = featureVector.copyOf(),
            modelVersion = modelVersion.trim(),
            detectionConfidence = detectionConfidence,
            createdAt = createdAt
        )

        fun validateVector(vector: FloatArray, expectedDimension: Int = DEFAULT_DIMENSION) {
            require(vector.size == expectedDimension) {
                "Embedding vector must have exactly $expectedDimension dimensions, got ${vector.size}."
            }
            var sumSq = 0.0
            for (value in vector) {
                require(value.isFinite()) { "Embedding vector must contain only finite floating-point values." }
                sumSq += value.toDouble() * value.toDouble()
            }
            require(sqrt(sumSq) > 0.0) { "Embedding vector must have a non-zero L2 norm." }
        }
    }
}
