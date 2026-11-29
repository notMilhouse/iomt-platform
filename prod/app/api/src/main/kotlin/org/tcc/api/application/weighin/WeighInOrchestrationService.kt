package org.tcc.api.application.weighin

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.tcc.api.domain.embedding.Embedding
import org.tcc.api.domain.embedding.EmbeddingRepository
import org.tcc.api.domain.event.LiveEventPublisherPort
import org.tcc.api.domain.event.MeasurementFailedEvent
import org.tcc.api.domain.event.MeasurementRecordedEvent
import org.tcc.api.domain.event.UnprofiledWeighInEvent
import org.tcc.api.domain.event.WeighInFailureReason
import org.tcc.api.domain.event.WeighInOutcomePublisherPort
import org.tcc.api.domain.measurement.Measurement
import org.tcc.api.domain.measurement.MeasurementRepository
import org.tcc.api.infrastructure.config.BiometricsProperties
import java.math.BigDecimal
import java.time.Instant

@Service
class WeighInOrchestrationService(
    private val embeddingRepository: EmbeddingRepository,
    private val measurementRepository: MeasurementRepository,
    private val weighInOutcomePublisher: WeighInOutcomePublisherPort,
    private val liveEventPublisher: LiveEventPublisherPort,
    private val biometricsProperties: BiometricsProperties
) {

    private val logger = LoggerFactory.getLogger(javaClass)

    fun handleUnprofiledWeighIn(event: UnprofiledWeighInEvent) {
        val now = Instant.now()

        val payloadError = validatePayload(event)
        if (payloadError != null) {
            logger.warn(
                "Rejecting invalid weigh-in payload (correlationId={}, deviceId={}): {}",
                event.correlationId,
                event.deviceId,
                payloadError
            )
            emitFailure(
                correlationId = event.correlationId,
                deviceId = event.deviceId,
                reason = WeighInFailureReason.INVALID_PAYLOAD,
                message = payloadError,
                bestDistance = null,
                retryAllowed = false,
                timestamp = now
            )
            return
        }

        if (event.modelVersion != biometricsProperties.activeModelVersion) {
            val detail = "Expected model version '${biometricsProperties.activeModelVersion}', " +
                "but received '${event.modelVersion}'."
            logger.warn(
                "Model version mismatch (correlationId={}, deviceId={}): {}",
                event.correlationId,
                event.deviceId,
                detail
            )
            emitFailure(
                correlationId = event.correlationId,
                deviceId = event.deviceId,
                reason = WeighInFailureReason.MODEL_VERSION_MISMATCH,
                message = detail,
                bestDistance = null,
                retryAllowed = false,
                timestamp = now
            )
            return
        }

        try {
            val maxDistance = biometricsProperties.maxCosineDistance
            val match = embeddingRepository.findClosestMatch(
                queryVector = event.embedding,
                modelVersion = event.modelVersion,
                maxDistance = maxDistance
            )

            if (match != null) {
                val measurement = Measurement.create(
                    profileId = match.profileId,
                    weightKg = event.weightKg,
                    sourceDeviceId = event.deviceId,
                    matchDistance = match.cosineDistance,
                    measuredAt = event.measuredAt,
                    recordedAt = now
                )
                val saved = measurementRepository.save(measurement)

                val recordedEvent = MeasurementRecordedEvent(
                    correlationId = event.correlationId,
                    deviceId = event.deviceId,
                    measurementId = saved.id,
                    profileId = match.profileId,
                    profileName = match.profileName,
                    weightKg = saved.weightKg,
                    cosineDistance = match.cosineDistance,
                    measuredAt = saved.measuredAt,
                    recordedAt = saved.recordedAt
                )

                logger.info(
                    "Matched weigh-in (correlationId={}, deviceId={}, profile={}, weightKg={}, distance={})",
                    event.correlationId,
                    event.deviceId,
                    match.profileName,
                    saved.weightKg,
                    match.cosineDistance
                )
                weighInOutcomePublisher.publishProfiled(recordedEvent)
                liveEventPublisher.publishMeasurementRecorded(recordedEvent)
            } else {
                val bestDistance = embeddingRepository.findBestDistance(
                    queryVector = event.embedding,
                    modelVersion = event.modelVersion
                )
                val detail = "No enrolled profile matched within cosine distance threshold $maxDistance"

                logger.info(
                    "Unmatched weigh-in (correlationId={}, deviceId={}, attempt={}, bestDistance={})",
                    event.correlationId,
                    event.deviceId,
                    event.attempt,
                    bestDistance
                )
                emitFailure(
                    correlationId = event.correlationId,
                    deviceId = event.deviceId,
                    reason = WeighInFailureReason.NO_PROFILE_MATCH,
                    message = detail,
                    bestDistance = bestDistance,
                    retryAllowed = true,
                    timestamp = now
                )
            }
        } catch (ex: Exception) {
            logger.error(
                "Internal error while processing weigh-in (correlationId={}, deviceId={})",
                event.correlationId,
                event.deviceId,
                ex
            )
            emitFailure(
                correlationId = event.correlationId,
                deviceId = event.deviceId,
                reason = WeighInFailureReason.INTERNAL_ERROR,
                message = "Transient error processing weigh-in measurement.",
                bestDistance = null,
                retryAllowed = true,
                timestamp = Instant.now()
            )
        }
    }

    private fun validatePayload(event: UnprofiledWeighInEvent): String? {
        if (event.deviceId.isBlank() || event.deviceId.length > Measurement.MAX_DEVICE_ID_LENGTH) {
            return "Device ID must be non-blank and at most ${Measurement.MAX_DEVICE_ID_LENGTH} characters."
        }
        if (event.correlationId.isBlank()) {
            return "Correlation ID must not be blank."
        }
        if (event.attempt < 1) {
            return "Attempt counter must be at least 1."
        }
        if (event.weightKg <= BigDecimal.ZERO || event.weightKg > Measurement.MAX_WEIGHT_KG) {
            return "Weight must be greater than 0 and at most ${Measurement.MAX_WEIGHT_KG} kg."
        }
        return runCatching {
            Embedding.validateVector(event.embedding, biometricsProperties.embeddingDimension)
            null
        }.getOrElse { it.message ?: "Invalid embedding vector." }
    }

    private fun emitFailure(
        correlationId: String,
        deviceId: String,
        reason: WeighInFailureReason,
        message: String,
        bestDistance: Float?,
        retryAllowed: Boolean,
        timestamp: Instant
    ) {
        val failedEvent = MeasurementFailedEvent(
            correlationId = correlationId,
            deviceId = deviceId,
            reason = reason,
            message = message,
            bestDistance = bestDistance,
            retryAllowed = retryAllowed,
            timestamp = timestamp
        )
        runCatching { weighInOutcomePublisher.publishFailed(failedEvent) }
            .onFailure { logger.error("Failed to publish MQTT failure event for device {}", deviceId, it) }
        runCatching { liveEventPublisher.publishMeasurementFailed(failedEvent) }
            .onFailure { logger.error("Failed to broadcast SSE failure event for device {}", deviceId, it) }
    }
}
