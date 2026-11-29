package org.tcc.api.infrastructure.mqtt.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import org.tcc.api.domain.event.MeasurementFailedEvent
import org.tcc.api.domain.event.MeasurementRecordedEvent
import org.tcc.api.domain.event.UnprofiledWeighInEvent
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

@JsonIgnoreProperties(ignoreUnknown = true)
data class UnprofiledMeasurementMessage(
    val schemaVersion: String = SCHEMA_VERSION,
    val correlationId: String,
    val deviceId: String,
    val attempt: Int = 1,
    val weightKg: BigDecimal,
    val measuredAt: Instant,
    val modelVersion: String,
    val embedding: List<Float>
) {
    fun toDomain(): UnprofiledWeighInEvent = UnprofiledWeighInEvent(
        schemaVersion = schemaVersion,
        correlationId = correlationId,
        deviceId = deviceId,
        attempt = attempt,
        weightKg = weightKg,
        measuredAt = measuredAt,
        modelVersion = modelVersion,
        embedding = embedding.toFloatArray()
    )

    companion object {
        const val SCHEMA_VERSION = "1.0"
    }
}

data class ProfiledMeasurementMessage(
    val schemaVersion: String = UnprofiledMeasurementMessage.SCHEMA_VERSION,
    val correlationId: String,
    val deviceId: String,
    val measurementId: UUID,
    val profileId: UUID,
    val profileName: String,
    val weightKg: BigDecimal,
    val cosineDistance: Float,
    val recordedAt: Instant
) {
    companion object {
        fun from(event: MeasurementRecordedEvent): ProfiledMeasurementMessage = ProfiledMeasurementMessage(
            correlationId = event.correlationId,
            deviceId = event.deviceId,
            measurementId = event.measurementId,
            profileId = event.profileId,
            profileName = event.profileName,
            weightKg = event.weightKg,
            cosineDistance = event.cosineDistance,
            recordedAt = event.recordedAt
        )
    }
}

data class FailedMeasurementMessage(
    val schemaVersion: String = UnprofiledMeasurementMessage.SCHEMA_VERSION,
    val correlationId: String,
    val deviceId: String,
    val reason: String,
    val message: String,
    val bestDistance: Float?,
    val retryAllowed: Boolean,
    val timestamp: Instant
) {
    companion object {
        fun from(event: MeasurementFailedEvent): FailedMeasurementMessage = FailedMeasurementMessage(
            correlationId = event.correlationId,
            deviceId = event.deviceId,
            reason = event.reason.name,
            message = event.message,
            bestDistance = event.bestDistance,
            retryAllowed = event.retryAllowed,
            timestamp = event.timestamp
        )
    }
}
