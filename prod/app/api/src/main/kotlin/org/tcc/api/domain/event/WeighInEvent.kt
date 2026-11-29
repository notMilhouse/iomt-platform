package org.tcc.api.domain.event

import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

enum class WeighInFailureReason {
    NO_PROFILE_MATCH,
    MODEL_VERSION_MISMATCH,
    INVALID_PAYLOAD,
    INTERNAL_ERROR
}

data class UnprofiledWeighInEvent(
    val schemaVersion: String,
    val correlationId: String,
    val deviceId: String,
    val attempt: Int,
    val weightKg: BigDecimal,
    val measuredAt: Instant,
    val modelVersion: String,
    val embedding: FloatArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is UnprofiledWeighInEvent) return false
        return schemaVersion == other.schemaVersion &&
            correlationId == other.correlationId &&
            deviceId == other.deviceId &&
            attempt == other.attempt &&
            weightKg.compareTo(other.weightKg) == 0 &&
            measuredAt == other.measuredAt &&
            modelVersion == other.modelVersion &&
            embedding.contentEquals(other.embedding)
    }

    override fun hashCode(): Int {
        var result = schemaVersion.hashCode()
        result = 31 * result + correlationId.hashCode()
        result = 31 * result + deviceId.hashCode()
        result = 31 * result + attempt
        result = 31 * result + weightKg.stripTrailingZeros().hashCode()
        result = 31 * result + measuredAt.hashCode()
        result = 31 * result + modelVersion.hashCode()
        result = 31 * result + embedding.contentHashCode()
        return result
    }
}

data class MeasurementRecordedEvent(
    val correlationId: String,
    val deviceId: String,
    val measurementId: UUID,
    val profileId: UUID,
    val profileName: String,
    val weightKg: BigDecimal,
    val cosineDistance: Float,
    val measuredAt: Instant,
    val recordedAt: Instant
)

data class MeasurementFailedEvent(
    val correlationId: String,
    val deviceId: String,
    val reason: WeighInFailureReason,
    val message: String,
    val bestDistance: Float?,
    val retryAllowed: Boolean,
    val timestamp: Instant
)
