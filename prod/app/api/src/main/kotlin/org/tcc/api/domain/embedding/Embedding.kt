package org.tcc.api.domain.embedding

import java.util.UUID

data class Embedding(
    val id: UUID = UUID.randomUUID(),
    val profileId: UUID,
    val featureVector: FloatArray
) {
    companion object {
        const val VECTOR_DIMENSION = 512

        fun validateVector(vector: FloatArray) {
            require(vector.size == VECTOR_DIMENSION) {
                "Embedding vector must have exactly $VECTOR_DIMENSION dimensions, got ${vector.size}"
            }
            require(vector.all { it.isFinite() }) {
                "Embedding vector must contain only finite float values"
            }
            var normSq = 0.0
            for (v in vector) {
                normSq += v.toDouble() * v.toDouble()
            }
            require(normSq > 0.0) {
                "Embedding vector must have non-zero norm"
            }
        }
    }

    init {
        validateVector(featureVector)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as Embedding

        if (id != other.id) return false
        if (profileId != other.profileId) return false
        if (!featureVector.contentEquals(other.featureVector)) return false

        return true
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + profileId.hashCode()
        result = 31 * result + featureVector.contentHashCode()
        return result
    }
}
