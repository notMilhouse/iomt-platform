package org.tcc.api.infrastructure.mqtt

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonInclude
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

@JsonIgnoreProperties(ignoreUnknown = true)
data class UnprofiledMeasurementPayload(
    val weightKg: BigDecimal? = null,
    val weightValue: BigDecimal? = null,
    val measuredAt: Instant? = null,
    val embedding: FloatArray? = null,
    val correlationId: String? = null
) {
    fun resolvedWeight(): BigDecimal? = weightKg ?: weightValue

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as UnprofiledMeasurementPayload
        return weightKg == other.weightKg &&
            weightValue == other.weightValue &&
            measuredAt == other.measuredAt &&
            (embedding contentEquals other.embedding) &&
            correlationId == other.correlationId
    }

    override fun hashCode(): Int {
        var result = weightKg?.hashCode() ?: 0
        result = 31 * result + (weightValue?.hashCode() ?: 0)
        result = 31 * result + (measuredAt?.hashCode() ?: 0)
        result = 31 * result + (embedding?.contentHashCode() ?: 0)
        result = 31 * result + (correlationId?.hashCode() ?: 0)
        return result
    }
}

@JsonInclude(JsonInclude.Include.NON_NULL)
data class RegisteredProfiledMeasurementPayload(
    val correlationId: String? = null,
    val profileId: UUID,
    val profileName: String,
    val measurementId: UUID,
    val weightKg: BigDecimal,
    val cosineDistance: Double,
    val recordedAt: Instant
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class FailedUnprofiledMeasurementPayload(
    val correlationId: String? = null,
    val reason: String,
    val bestDistance: Double? = null,
    val retryAllowed: Boolean
)
