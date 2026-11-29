package org.tcc.api.infrastructure.mqtt.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.databind.JsonNode
import org.tcc.api.application.device.dto.DeviceStatusPayload
import org.tcc.api.domain.event.IomtMetricReading
import org.tcc.api.domain.event.IomtRecordedMetricSummary
import org.tcc.api.domain.event.IomtTelemetryEvent
import org.tcc.api.domain.event.IomtTelemetryFailedEvent
import org.tcc.api.domain.event.IomtTelemetryRecordedEvent
import org.tcc.api.domain.event.MeasurementFailedEvent
import org.tcc.api.domain.event.MeasurementRecordedEvent
import org.tcc.api.domain.event.UnprofiledWeighInEvent
import org.tcc.api.domain.identity.IdentityAssertion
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

@JsonIgnoreProperties(ignoreUnknown = true)
data class DeviceStatusMessage(
    val status: String,
    val displayName: String? = null,
    val deviceType: String? = null,
    val firmwareVersion: String? = null,
    val capabilities: JsonNode? = null,
    val capabilitiesJson: String? = null,
    val timestamp: Instant? = null
) {
    fun toPayload(): DeviceStatusPayload {
        val resolvedCapabilities = when {
            capabilities != null && !capabilities.isNull -> capabilities.toString()
            !capabilitiesJson.isNullOrBlank() -> capabilitiesJson
            else -> null
        }
        return DeviceStatusPayload(
            status = status,
            displayName = displayName,
            deviceType = deviceType,
            firmwareVersion = firmwareVersion,
            capabilitiesJson = resolvedCapabilities,
            timestamp = timestamp
        )
    }
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class IomtIdentityMessage(
    val modality: String,
    val modelVersion: String? = null,
    val vector: List<Float>? = null,
    val credentialValue: String? = null
) {
    fun toDomain(): IdentityAssertion = IdentityAssertion(
        modality = modality,
        modelVersion = modelVersion,
        vector = vector?.toFloatArray(),
        credentialValue = credentialValue
    )
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class IomtMetricReadingMessage(
    val type: String,
    val value: Double,
    val unit: String,
    val metadata: JsonNode? = null
) {
    fun toDomain(): IomtMetricReading = IomtMetricReading(
        type = type,
        value = value,
        unit = unit,
        metadataJson = metadata?.takeIf { !it.isNull }?.toString() ?: "{}"
    )
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class IomtUnprofiledTelemetryMessage(
    val schemaVersion: String = SCHEMA_VERSION,
    val correlationId: String,
    val clusterId: String? = null,
    val moduleId: String? = null,
    val attempt: Int = 1,
    val measuredAt: Instant,
    val identity: IomtIdentityMessage,
    val metrics: List<IomtMetricReadingMessage>
) {
    fun toDomain(topicClusterSlug: String, topicModuleId: String): IomtTelemetryEvent = IomtTelemetryEvent(
        schemaVersion = schemaVersion,
        correlationId = correlationId,
        clusterSlug = clusterId?.trim()?.takeIf { it.isNotEmpty() } ?: topicClusterSlug,
        moduleId = moduleId?.trim()?.takeIf { it.isNotEmpty() } ?: topicModuleId,
        attempt = attempt,
        measuredAt = measuredAt,
        identity = identity.toDomain(),
        metrics = metrics.map { it.toDomain() }
    )

    companion object {
        const val SCHEMA_VERSION = "2.0"
    }
}

data class IomtProfiledTelemetryMessage(
    val schemaVersion: String = IomtUnprofiledTelemetryMessage.SCHEMA_VERSION,
    val correlationId: String,
    val clusterId: String,
    val moduleId: String,
    val profileId: UUID,
    val profileName: String,
    val modality: String,
    val confidence: Float,
    val measuredAt: Instant,
    val recordedAt: Instant,
    val metrics: List<IomtRecordedMetricSummary>
) {
    companion object {
        fun from(event: IomtTelemetryRecordedEvent): IomtProfiledTelemetryMessage =
            IomtProfiledTelemetryMessage(
                correlationId = event.correlationId,
                clusterId = event.clusterSlug,
                moduleId = event.moduleId,
                profileId = event.profileId,
                profileName = event.profileName,
                modality = event.modality,
                confidence = event.confidence,
                measuredAt = event.measuredAt,
                recordedAt = event.recordedAt,
                metrics = event.metrics
            )
    }
}

data class IomtFailedTelemetryMessage(
    val schemaVersion: String = IomtUnprofiledTelemetryMessage.SCHEMA_VERSION,
    val correlationId: String,
    val clusterId: String,
    val moduleId: String,
    val reason: String,
    val message: String,
    val bestDistance: Float?,
    val retryAllowed: Boolean,
    val timestamp: Instant
) {
    companion object {
        fun from(event: IomtTelemetryFailedEvent): IomtFailedTelemetryMessage =
            IomtFailedTelemetryMessage(
                correlationId = event.correlationId,
                clusterId = event.clusterSlug,
                moduleId = event.moduleId,
                reason = event.reason.name,
                message = event.message,
                bestDistance = event.bestDistance,
                retryAllowed = event.retryAllowed,
                timestamp = event.timestamp
            )
    }
}
