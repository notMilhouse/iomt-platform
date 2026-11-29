package org.tcc.api.application.weighin

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.tcc.api.application.device.DeviceService
import org.tcc.api.application.identity.FaceEmbeddingIdentityResolver
import org.tcc.api.domain.event.IomtRecordedMetricSummary
import org.tcc.api.domain.event.IomtTelemetryEvent
import org.tcc.api.domain.event.IomtTelemetryFailedEvent
import org.tcc.api.domain.event.IomtTelemetryRecordedEvent
import org.tcc.api.domain.event.LiveEventPublisherPort
import org.tcc.api.domain.event.MeasurementFailedEvent
import org.tcc.api.domain.event.MeasurementRecordedEvent
import org.tcc.api.domain.event.UnassignedMeasurementEvent
import org.tcc.api.domain.event.UnprofiledWeighInEvent
import org.tcc.api.domain.event.WeighInFailureReason
import org.tcc.api.domain.event.WeighInOutcomePublisherPort
import org.tcc.api.domain.identity.IdentityAssertion
import org.tcc.api.domain.identity.IdentityResolutionResult
import org.tcc.api.domain.identity.IdentityResolverPort
import org.tcc.api.domain.measurement.Measurement
import org.tcc.api.domain.measurement.MeasurementRepository
import org.tcc.api.domain.metric.HealthMetric
import org.tcc.api.domain.metric.HealthMetricRepository
import org.tcc.api.domain.unassigned.UnassignedMeasurement
import org.tcc.api.domain.unassigned.UnassignedMeasurementRepository
import org.tcc.api.infrastructure.config.BiometricsProperties
import org.tcc.api.infrastructure.metrics.HubMetrics
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

@Service
class WeighInOrchestrationService(
    identityResolvers: List<IdentityResolverPort>,
    private val measurementRepository: MeasurementRepository,
    private val healthMetricRepository: HealthMetricRepository,
    private val unassignedMeasurementRepository: UnassignedMeasurementRepository,
    private val deviceService: DeviceService,
    private val weighInOutcomePublisher: WeighInOutcomePublisherPort,
    private val liveEventPublisher: LiveEventPublisherPort,
    private val biometricsProperties: BiometricsProperties,
    private val hubMetrics: HubMetrics
) {

    private val logger = LoggerFactory.getLogger(javaClass)
    private val resolversByModality: Map<String, IdentityResolverPort> =
        identityResolvers.associateBy { it.modality.lowercase() }

    fun handleUnprofiledWeighIn(event: UnprofiledWeighInEvent) {
        val now = Instant.now()
        val householdId = deviceService.resolveHouseholdIdForDevice(event.deviceId)
        val clusterId = deviceService.resolveClusterIdForDevice(event.deviceId)

        val payloadError = validateLegacyPayload(event)
        if (payloadError != null) {
            logger.warn(
                "Rejecting invalid weigh-in payload (correlationId={}, deviceId={}): {}",
                event.correlationId,
                event.deviceId,
                payloadError
            )
            emitLegacyFailure(
                correlationId = event.correlationId,
                deviceId = event.deviceId,
                householdId = householdId,
                reason = WeighInFailureReason.INVALID_PAYLOAD,
                message = payloadError,
                bestDistance = null,
                retryAllowed = false,
                timestamp = now
            )
            return
        }

        val resolver = resolversByModality[FaceEmbeddingIdentityResolver.MODALITY]
            ?: run {
                emitLegacyFailure(
                    correlationId = event.correlationId,
                    deviceId = event.deviceId,
                    householdId = householdId,
                    reason = WeighInFailureReason.INTERNAL_ERROR,
                    message = "Face embedding identity resolver is not configured.",
                    bestDistance = null,
                    retryAllowed = false,
                    timestamp = now
                )
                return
            }

        try {
            val assertion = IdentityAssertion(
                modality = FaceEmbeddingIdentityResolver.MODALITY,
                modelVersion = event.modelVersion,
                vector = event.embedding,
                householdId = householdId
            )

            when (val resolution = resolver.resolve(assertion)) {
                is IdentityResolutionResult.Matched -> {
                    val distance = resolution.distance ?: 0.0f
                    val measurement = Measurement.create(
                        profileId = resolution.profileId,
                        weightKg = event.weightKg,
                        sourceDeviceId = event.deviceId,
                        matchDistance = distance,
                        measuredAt = event.measuredAt,
                        recordedAt = now
                    )
                    val saved = measurementRepository.save(measurement)

                    healthMetricRepository.save(
                        HealthMetric.create(
                            profileId = resolution.profileId,
                            clusterId = clusterId,
                            sourceDeviceId = event.deviceId,
                            metricType = HealthMetric.TYPE_WEIGHT_KG,
                            metricValue = saved.weightKg.toDouble(),
                            unit = HealthMetric.UNIT_KG,
                            matchModality = resolution.modality,
                            matchConfidence = resolution.confidence,
                            measuredAt = saved.measuredAt,
                            recordedAt = saved.recordedAt
                        )
                    )

                    val recordedEvent = MeasurementRecordedEvent(
                        correlationId = event.correlationId,
                        deviceId = event.deviceId,
                        measurementId = saved.id,
                        profileId = resolution.profileId,
                        profileName = resolution.profileName,
                        weightKg = saved.weightKg,
                        cosineDistance = distance,
                        measuredAt = saved.measuredAt,
                        recordedAt = saved.recordedAt,
                        householdId = householdId
                    )

                    hubMetrics.recordWeighIn("profiled", event.deviceId, "none")
                    hubMetrics.recordWeighInLatency(saved.measuredAt, saved.recordedAt)

                    logger.info(
                        "Matched weigh-in (correlationId={}, deviceId={}, profile={}, weightKg={}, distance={})",
                        event.correlationId,
                        event.deviceId,
                        resolution.profileName,
                        saved.weightKg,
                        distance
                    )
                    weighInOutcomePublisher.publishProfiled(recordedEvent)
                    liveEventPublisher.publishMeasurementRecorded(recordedEvent)
                }

                is IdentityResolutionResult.Unmatched -> {
                    val isNoMatch = resolution.reason == WeighInFailureReason.NO_PROFILE_MATCH
                    val shouldQueue = isNoMatch && event.attempt >= biometricsProperties.maxRetriesBeforeQueue
                    val retryAllowed = if (isNoMatch) !shouldQueue else resolution.retryAllowed

                    if (shouldQueue) {
                        queueUnassignedMeasurement(
                            householdId = householdId,
                            deviceId = event.deviceId,
                            weightKg = event.weightKg,
                            bestDistance = resolution.bestDistance,
                            candidateProfileId = resolution.candidateProfileId,
                            measuredAt = event.measuredAt,
                            recordedAt = now
                        )
                    }

                    logger.info(
                        "Unmatched weigh-in (correlationId={}, deviceId={}, attempt={}, reason={}, bestDistance={}, queued={})",
                        event.correlationId,
                        event.deviceId,
                        event.attempt,
                        resolution.reason,
                        resolution.bestDistance,
                        shouldQueue
                    )
                    emitLegacyFailure(
                        correlationId = event.correlationId,
                        deviceId = event.deviceId,
                        householdId = householdId,
                        reason = resolution.reason,
                        message = resolution.message,
                        bestDistance = resolution.bestDistance,
                        retryAllowed = retryAllowed,
                        timestamp = now
                    )
                }
            }
        } catch (ex: Exception) {
            logger.error(
                "Internal error while processing weigh-in (correlationId={}, deviceId={})",
                event.correlationId,
                event.deviceId,
                ex
            )
            emitLegacyFailure(
                correlationId = event.correlationId,
                deviceId = event.deviceId,
                householdId = householdId,
                reason = WeighInFailureReason.INTERNAL_ERROR,
                message = "Transient error processing weigh-in measurement.",
                bestDistance = null,
                retryAllowed = true,
                timestamp = Instant.now()
            )
        }
    }

    fun handleIomtTelemetry(event: IomtTelemetryEvent) {
        val now = Instant.now()
        val cluster = deviceService.resolveOrCreateCluster(event.clusterSlug)
        val householdId = cluster.householdId

        val payloadError = validateIomtPayload(event)
        if (payloadError != null) {
            emitIomtFailure(
                correlationId = event.correlationId,
                clusterSlug = event.clusterSlug,
                moduleId = event.moduleId,
                householdId = householdId,
                reason = WeighInFailureReason.INVALID_PAYLOAD,
                message = payloadError,
                bestDistance = null,
                retryAllowed = false,
                timestamp = now
            )
            return
        }

        val resolver = resolversByModality[event.identity.modality.trim().lowercase()]
        if (resolver == null) {
            emitIomtFailure(
                correlationId = event.correlationId,
                clusterSlug = event.clusterSlug,
                moduleId = event.moduleId,
                householdId = householdId,
                reason = WeighInFailureReason.UNSUPPORTED_MODALITY,
                message = "Unsupported identity modality '${event.identity.modality}'.",
                bestDistance = null,
                retryAllowed = false,
                timestamp = now
            )
            return
        }

        try {
            val assertion = event.identity.copy(householdId = householdId)
            when (val resolution = resolver.resolve(assertion)) {
                is IdentityResolutionResult.Matched -> {
                    val savedMetrics = healthMetricRepository.saveAll(
                        event.metrics.map { reading ->
                            HealthMetric.create(
                                profileId = resolution.profileId,
                                clusterId = cluster.id,
                                sourceDeviceId = event.moduleId,
                                metricType = reading.type,
                                metricValue = reading.value,
                                unit = reading.unit,
                                matchModality = resolution.modality,
                                matchConfidence = resolution.confidence,
                                metadataJson = reading.metadataJson,
                                measuredAt = event.measuredAt,
                                recordedAt = now
                            )
                        }
                    )

                    val weightReading = event.metrics.firstOrNull {
                        it.type.equals(HealthMetric.TYPE_WEIGHT_KG, ignoreCase = true)
                    }
                    var recordedWeightEvent: MeasurementRecordedEvent? = null
                    if (weightReading != null && weightReading.value > 0.0 && weightReading.value <= 999.99) {
                        val savedWeight = measurementRepository.save(
                            Measurement.create(
                                profileId = resolution.profileId,
                                weightKg = BigDecimal.valueOf(weightReading.value),
                                sourceDeviceId = event.moduleId,
                                matchDistance = resolution.distance,
                                measuredAt = event.measuredAt,
                                recordedAt = now
                            )
                        )
                        recordedWeightEvent = MeasurementRecordedEvent(
                            correlationId = event.correlationId,
                            deviceId = event.moduleId,
                            measurementId = savedWeight.id,
                            profileId = resolution.profileId,
                            profileName = resolution.profileName,
                            weightKg = savedWeight.weightKg,
                            cosineDistance = resolution.distance ?: 0.0f,
                            measuredAt = savedWeight.measuredAt,
                            recordedAt = savedWeight.recordedAt,
                            householdId = householdId
                        )
                    }

                    val recordedTelemetry = IomtTelemetryRecordedEvent(
                        correlationId = event.correlationId,
                        clusterSlug = cluster.slug,
                        moduleId = event.moduleId,
                        profileId = resolution.profileId,
                        profileName = resolution.profileName,
                        modality = resolution.modality,
                        confidence = resolution.confidence,
                        measuredAt = event.measuredAt,
                        recordedAt = now,
                        metrics = savedMetrics.map {
                            IomtRecordedMetricSummary(
                                id = it.id,
                                type = it.metricType,
                                value = it.metricValue,
                                unit = it.unit
                            )
                        },
                        householdId = householdId
                    )

                    hubMetrics.recordWeighIn("profiled", event.moduleId, "none")
                    hubMetrics.recordWeighInLatency(event.measuredAt, now)

                    weighInOutcomePublisher.publishIomtProfiled(recordedTelemetry)
                    liveEventPublisher.publishIomtTelemetryRecorded(recordedTelemetry)
                    if (recordedWeightEvent != null) {
                        liveEventPublisher.publishMeasurementRecorded(recordedWeightEvent)
                    }
                }

                is IdentityResolutionResult.Unmatched -> {
                    val isNoMatch = resolution.reason == WeighInFailureReason.NO_PROFILE_MATCH
                    val shouldQueue = isNoMatch && event.attempt >= biometricsProperties.maxRetriesBeforeQueue
                    val retryAllowed = if (isNoMatch) !shouldQueue else resolution.retryAllowed

                    if (shouldQueue) {
                        val weightReading = event.metrics.firstOrNull {
                            it.type.equals(HealthMetric.TYPE_WEIGHT_KG, ignoreCase = true)
                        }
                        if (weightReading != null && weightReading.value > 0.0 && weightReading.value <= 999.99) {
                            queueUnassignedMeasurement(
                                householdId = householdId,
                                deviceId = event.moduleId,
                                weightKg = BigDecimal.valueOf(weightReading.value),
                                bestDistance = resolution.bestDistance,
                                candidateProfileId = resolution.candidateProfileId,
                                measuredAt = event.measuredAt,
                                recordedAt = now
                            )
                        }
                    }

                    emitIomtFailure(
                        correlationId = event.correlationId,
                        clusterSlug = cluster.slug,
                        moduleId = event.moduleId,
                        householdId = householdId,
                        reason = resolution.reason,
                        message = resolution.message,
                        bestDistance = resolution.bestDistance,
                        retryAllowed = retryAllowed,
                        timestamp = now
                    )
                }
            }
        } catch (ex: Exception) {
            logger.error(
                "Internal error processing IoMT telemetry (correlationId={}, cluster={}, module={})",
                event.correlationId,
                event.clusterSlug,
                event.moduleId,
                ex
            )
            emitIomtFailure(
                correlationId = event.correlationId,
                clusterSlug = event.clusterSlug,
                moduleId = event.moduleId,
                householdId = householdId,
                reason = WeighInFailureReason.INTERNAL_ERROR,
                message = "Transient error processing IoMT telemetry.",
                bestDistance = null,
                retryAllowed = true,
                timestamp = Instant.now()
            )
        }
    }

    private fun queueUnassignedMeasurement(
        householdId: UUID,
        deviceId: String,
        weightKg: BigDecimal,
        bestDistance: Float?,
        candidateProfileId: UUID?,
        measuredAt: Instant,
        recordedAt: Instant
    ) {
        val saved = unassignedMeasurementRepository.save(
            UnassignedMeasurement.create(
                householdId = householdId,
                deviceId = deviceId,
                weightKg = weightKg,
                bestDistance = bestDistance,
                candidateProfileId = candidateProfileId,
                measuredAt = measuredAt,
                recordedAt = recordedAt
            )
        )
        runCatching {
            liveEventPublisher.publishMeasurementUnassigned(
                UnassignedMeasurementEvent(
                    id = saved.id,
                    householdId = saved.householdId,
                    deviceId = saved.deviceId,
                    weightKg = saved.weightKg,
                    bestDistance = saved.bestDistance,
                    candidateProfileId = saved.candidateProfileId,
                    measuredAt = saved.measuredAt,
                    recordedAt = saved.recordedAt,
                    expiresAt = saved.expiresAt
                )
            )
        }.onFailure {
            logger.error("Failed to broadcast SSE unassigned measurement event for device {}", deviceId, it)
        }
    }

    private fun validateLegacyPayload(event: UnprofiledWeighInEvent): String? {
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
        return null
    }

    private fun validateIomtPayload(event: IomtTelemetryEvent): String? {
        if (event.clusterSlug.isBlank() || event.clusterSlug.length > 64) {
            return "Cluster ID must be non-blank and at most 64 characters."
        }
        if (event.moduleId.isBlank() || event.moduleId.length > Measurement.MAX_DEVICE_ID_LENGTH) {
            return "Module ID must be non-blank and at most ${Measurement.MAX_DEVICE_ID_LENGTH} characters."
        }
        if (event.correlationId.isBlank()) {
            return "Correlation ID must not be blank."
        }
        if (event.attempt < 1) {
            return "Attempt counter must be at least 1."
        }
        if (event.metrics.isEmpty()) {
            return "Telemetry payload must include at least one metric reading."
        }
        for (reading in event.metrics) {
            if (reading.type.isBlank() || reading.unit.isBlank() || !reading.value.isFinite()) {
                return "Every telemetry metric must have non-blank type, unit, and finite value."
            }
        }
        return null
    }

    private fun emitLegacyFailure(
        correlationId: String,
        deviceId: String,
        householdId: UUID,
        reason: WeighInFailureReason,
        message: String,
        bestDistance: Float?,
        retryAllowed: Boolean,
        timestamp: Instant
    ) {
        hubMetrics.recordWeighIn("failed", deviceId, reason.name)
        val failedEvent = MeasurementFailedEvent(
            correlationId = correlationId,
            deviceId = deviceId,
            reason = reason,
            message = message,
            bestDistance = bestDistance,
            retryAllowed = retryAllowed,
            timestamp = timestamp,
            householdId = householdId
        )
        runCatching { weighInOutcomePublisher.publishFailed(failedEvent) }
            .onFailure { logger.error("Failed to publish MQTT failure event for device {}", deviceId, it) }
        runCatching { liveEventPublisher.publishMeasurementFailed(failedEvent) }
            .onFailure { logger.error("Failed to broadcast SSE failure event for device {}", deviceId, it) }
    }

    private fun emitIomtFailure(
        correlationId: String,
        clusterSlug: String,
        moduleId: String,
        householdId: UUID,
        reason: WeighInFailureReason,
        message: String,
        bestDistance: Float?,
        retryAllowed: Boolean,
        timestamp: Instant
    ) {
        hubMetrics.recordWeighIn("failed", moduleId, reason.name)
        val iomtFailed = IomtTelemetryFailedEvent(
            correlationId = correlationId,
            clusterSlug = clusterSlug,
            moduleId = moduleId,
            reason = reason,
            message = message,
            bestDistance = bestDistance,
            retryAllowed = retryAllowed,
            timestamp = timestamp,
            householdId = householdId
        )
        val sseFailed = MeasurementFailedEvent(
            correlationId = correlationId,
            deviceId = moduleId,
            reason = reason,
            message = message,
            bestDistance = bestDistance,
            retryAllowed = retryAllowed,
            timestamp = timestamp,
            householdId = householdId
        )
        runCatching { weighInOutcomePublisher.publishIomtFailed(iomtFailed) }
            .onFailure { logger.error("Failed to publish IoMT MQTT failure event for module {}", moduleId, it) }
        runCatching { liveEventPublisher.publishMeasurementFailed(sseFailed) }
            .onFailure { logger.error("Failed to broadcast SSE failure event for module {}", moduleId, it) }
    }
}
