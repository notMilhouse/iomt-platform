package org.tcc.api.infrastructure.mqtt

import com.fasterxml.jackson.core.JsonProcessingException
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.tcc.api.application.embedding.EmbeddingService
import org.tcc.api.application.measurement.MeasurementService
import org.tcc.api.application.measurement.dto.CreateMeasurementRequest
import org.tcc.api.application.profile.ProfileService
import org.tcc.api.domain.embedding.Embedding
import org.tcc.api.domain.measurement.Measurement
import java.math.BigDecimal
import java.time.Instant

@Component
class MeasurementMqttHandler(
    private val embeddingService: EmbeddingService,
    private val measurementService: MeasurementService,
    private val profileService: ProfileService,
    private val mqttPublisher: MqttPublisher,
    private val objectMapper: ObjectMapper
) {

    private val logger = LoggerFactory.getLogger(javaClass)

    fun handleRawMessage(rawPayload: String) {
        val payload = try {
            objectMapper.readValue(rawPayload, UnprofiledMeasurementPayload::class.java)
        } catch (ex: JsonProcessingException) {
            logger.warn("Rejected malformed MQTT payload on {}: {}", MqttTopics.MEASUREMENT_TAKEN_UNPROFILED, ex.originalMessage)
            publishFailure(
                correlationId = null,
                reason = "INVALID_PAYLOAD",
                bestDistance = null,
                retryAllowed = false
            )
            return
        }

        val correlationId = payload.correlationId
        val weight = payload.resolvedWeight()
        if (weight == null || weight <= BigDecimal.ZERO || weight > Measurement.MAX_WEIGHT_KG) {
            logger.warn("Rejected measurement with invalid weight={} correlationId={}", weight, correlationId)
            publishFailure(
                correlationId = correlationId,
                reason = "INVALID_WEIGHT",
                bestDistance = null,
                retryAllowed = false
            )
            return
        }

        val embedding = payload.embedding
        if (embedding == null || !isValidEmbedding(embedding)) {
            logger.warn("Rejected measurement with invalid embedding correlationId={}", correlationId)
            publishFailure(
                correlationId = correlationId,
                reason = "INVALID_EMBEDDING",
                bestDistance = null,
                retryAllowed = true
            )
            return
        }

        try {
            val match = embeddingService.findBestMatch(embedding)
            if (match == null) {
                val bestDistance = embeddingService.findNearestDistance(embedding)
                logger.info(
                    "No profile matched within cosine distance threshold (bestDistance={}, correlationId={})",
                    bestDistance,
                    correlationId
                )
                publishFailure(
                    correlationId = correlationId,
                    reason = "NO_PROFILE_MATCH",
                    bestDistance = bestDistance,
                    retryAllowed = true
                )
                return
            }

            val profile = profileService.getProfileById(match.profileId)
            if (profile == null) {
                publishFailure(
                    correlationId = correlationId,
                    reason = "PROFILE_NOT_FOUND",
                    bestDistance = match.distance,
                    retryAllowed = true
                )
                return
            }

            val savedMeasurement = measurementService.createMeasurement(
                CreateMeasurementRequest(
                    value = weight,
                    profileId = profile.id,
                    measuredAt = payload.measuredAt ?: Instant.now()
                )
            )

            val response = RegisteredProfiledMeasurementPayload(
                correlationId = correlationId,
                profileId = profile.id,
                profileName = profile.name,
                measurementId = savedMeasurement.id,
                weightKg = savedMeasurement.value,
                cosineDistance = match.distance,
                recordedAt = savedMeasurement.recordedAt
            )
            mqttPublisher.publish(MqttTopics.MEASUREMENT_REGISTERED_PROFILED, response)
            logger.info(
                "Registered measurement id={} for profile={} (distance={}, correlationId={})",
                savedMeasurement.id,
                profile.id,
                match.distance,
                correlationId
            )
        } catch (ex: Exception) {
            logger.error("Failed to process unprofiled measurement correlationId={}", correlationId, ex)
            publishFailure(
                correlationId = correlationId,
                reason = "PROCESSING_ERROR",
                bestDistance = null,
                retryAllowed = true
            )
        }
    }

    private fun isValidEmbedding(vector: FloatArray): Boolean {
        return runCatching { Embedding.validateVector(vector) }.isSuccess
    }

    private fun publishFailure(
        correlationId: String?,
        reason: String,
        bestDistance: Double?,
        retryAllowed: Boolean
    ) {
        val failure = FailedUnprofiledMeasurementPayload(
            correlationId = correlationId,
            reason = reason,
            bestDistance = bestDistance,
            retryAllowed = retryAllowed
        )
        mqttPublisher.publish(MqttTopics.MEASUREMENT_FAILED_UNPROFILED, failure)
    }
}
