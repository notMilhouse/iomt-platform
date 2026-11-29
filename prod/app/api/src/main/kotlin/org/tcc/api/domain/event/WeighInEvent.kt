package org.tcc.api.domain.event

import org.tcc.api.domain.identity.IdentityAssertion
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

enum class WeighInFailureReason {
    NO_PROFILE_MATCH,
    MODEL_VERSION_MISMATCH,
    UNSUPPORTED_MODALITY,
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
    val recordedAt: Instant,
    val householdId: UUID? = null
)

data class MeasurementFailedEvent(
    val correlationId: String,
    val deviceId: String,
    val reason: WeighInFailureReason,
    val message: String,
    val bestDistance: Float?,
    val retryAllowed: Boolean,
    val timestamp: Instant,
    val householdId: UUID? = null
)

data class UnassignedMeasurementEvent(
    val id: UUID,
    val householdId: UUID,
    val deviceId: String,
    val weightKg: BigDecimal,
    val bestDistance: Float?,
    val candidateProfileId: UUID?,
    val measuredAt: Instant,
    val recordedAt: Instant,
    val expiresAt: Instant
)

data class DeviceStatusEvent(
    val householdId: UUID,
    val clusterSlug: String,
    val deviceId: String,
    val displayName: String,
    val deviceType: String,
    val status: String,
    val firmwareVersion: String?,
    val lastSeenAt: Instant
)

data class IomtMetricReading(
    val type: String,
    val value: Double,
    val unit: String,
    val metadataJson: String = "{}"
)

data class IomtTelemetryEvent(
    val schemaVersion: String,
    val correlationId: String,
    val clusterSlug: String,
    val moduleId: String,
    val attempt: Int,
    val measuredAt: Instant,
    val identity: IdentityAssertion,
    val metrics: List<IomtMetricReading>
)

data class IomtRecordedMetricSummary(
    val id: UUID,
    val type: String,
    val value: Double,
    val unit: String
)

data class IomtTelemetryRecordedEvent(
    val correlationId: String,
    val clusterSlug: String,
    val moduleId: String,
    val profileId: UUID,
    val profileName: String,
    val modality: String,
    val confidence: Float,
    val measuredAt: Instant,
    val recordedAt: Instant,
    val metrics: List<IomtRecordedMetricSummary>,
    val householdId: UUID? = null
)

data class IomtTelemetryFailedEvent(
    val correlationId: String,
    val clusterSlug: String,
    val moduleId: String,
    val reason: WeighInFailureReason,
    val message: String,
    val bestDistance: Float?,
    val retryAllowed: Boolean,
    val timestamp: Instant,
    val householdId: UUID? = null
)
