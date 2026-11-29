package org.tcc.api.application.weighin

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.tcc.api.application.device.DeviceService
import org.tcc.api.application.identity.FaceEmbeddingIdentityResolver
import org.tcc.api.domain.DomainModelsTest
import org.tcc.api.domain.auth.Household
import org.tcc.api.domain.device.Cluster
import org.tcc.api.domain.embedding.EmbeddingMatch
import org.tcc.api.domain.embedding.EmbeddingRepository
import org.tcc.api.domain.event.IomtMetricReading
import org.tcc.api.domain.event.IomtTelemetryEvent
import org.tcc.api.domain.event.IomtTelemetryRecordedEvent
import org.tcc.api.domain.event.LiveEventPublisherPort
import org.tcc.api.domain.event.MeasurementFailedEvent
import org.tcc.api.domain.event.MeasurementRecordedEvent
import org.tcc.api.domain.event.UnassignedMeasurementEvent
import org.tcc.api.domain.event.UnprofiledWeighInEvent
import org.tcc.api.domain.event.WeighInFailureReason
import org.tcc.api.domain.event.WeighInOutcomePublisherPort
import org.tcc.api.domain.identity.IdentityAssertion
import org.tcc.api.domain.measurement.MeasurementRepository
import org.tcc.api.domain.metric.HealthMetric
import org.tcc.api.domain.metric.HealthMetricRepository
import org.tcc.api.domain.unassigned.UnassignedMeasurementRepository
import org.tcc.api.infrastructure.config.BiometricsProperties
import org.tcc.api.infrastructure.metrics.HubMetrics
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

class WeighInOrchestrationServiceTest {

    private val householdId = Household.DEFAULT_HOUSEHOLD_ID
    private val clusterId = Cluster.DEFAULT_CLUSTER_ID
    private val embeddingRepository: EmbeddingRepository = mockk()
    private val measurementRepository: MeasurementRepository = mockk()
    private val healthMetricRepository: HealthMetricRepository = mockk()
    private val unassignedMeasurementRepository: UnassignedMeasurementRepository = mockk()
    private val deviceService: DeviceService = mockk()
    private val outcomePublisher: WeighInOutcomePublisherPort = mockk()
    private val liveEventPublisher: LiveEventPublisherPort = mockk()
    private val biometricsProperties = BiometricsProperties(
        maxCosineDistance = 0.45,
        activeModelVersion = "buffalo_s:w600k_mbf:v1",
        embeddingDimension = 512,
        maxRetriesBeforeQueue = 3
    )
    private val hubMetrics = HubMetrics(SimpleMeterRegistry())
    private val faceResolver = FaceEmbeddingIdentityResolver(embeddingRepository, biometricsProperties, hubMetrics)

    private val service = WeighInOrchestrationService(
        identityResolvers = listOf(faceResolver),
        measurementRepository = measurementRepository,
        healthMetricRepository = healthMetricRepository,
        unassignedMeasurementRepository = unassignedMeasurementRepository,
        deviceService = deviceService,
        weighInOutcomePublisher = outcomePublisher,
        liveEventPublisher = liveEventPublisher,
        biometricsProperties = biometricsProperties,
        hubMetrics = hubMetrics
    )

    @BeforeEach
    fun setUp() {
        every { deviceService.resolveHouseholdIdForDevice(any(), any()) } returns householdId
        every { deviceService.resolveClusterIdForDevice(any(), any()) } returns clusterId
        every { deviceService.resolveOrCreateCluster(any()) } returns Cluster(
            id = clusterId,
            householdId = householdId,
            slug = "home-main",
            name = "Home Main",
            location = "Home",
            createdAt = Instant.now()
        )
    }

    @Test
    fun `matched weigh-in persists measurement and WEIGHT_KG metric and publishes MQTT and SSE events`() {
        val profileId = UUID.randomUUID()
        val event = sampleEvent()
        val mqttSlot = slot<MeasurementRecordedEvent>()
        val sseSlot = slot<MeasurementRecordedEvent>()

        every {
            embeddingRepository.findClosestMatch(any(), "buffalo_s:w600k_mbf:v1", 0.45, householdId)
        } returns EmbeddingMatch(profileId, "Gabriel", 0.21f)
        every { measurementRepository.save(any()) } answers { firstArg() }
        every { healthMetricRepository.save(any()) } answers { firstArg() }
        every { outcomePublisher.publishProfiled(capture(mqttSlot)) } just runs
        every { liveEventPublisher.publishMeasurementRecorded(capture(sseSlot)) } just runs

        service.handleUnprofiledWeighIn(event)

        verify(exactly = 1) { measurementRepository.save(any()) }
        verify(exactly = 1) { healthMetricRepository.save(match { it.metricType == HealthMetric.TYPE_WEIGHT_KG }) }
        assertEquals(profileId, mqttSlot.captured.profileId)
        assertEquals("Gabriel", mqttSlot.captured.profileName)
        assertEquals(BigDecimal("78.65"), mqttSlot.captured.weightKg)
        assertEquals(0.21f, mqttSlot.captured.cosineDistance)
        assertEquals(mqttSlot.captured, sseSlot.captured)
    }

    @Test
    fun `unmatched weigh-in on attempt 1 publishes NO_PROFILE_MATCH with retryAllowed true without queueing`() {
        val event = sampleEvent(attempt = 1)
        val failedSlot = slot<MeasurementFailedEvent>()
        val candidateId = UUID.randomUUID()

        every { embeddingRepository.findClosestMatch(any(), "buffalo_s:w600k_mbf:v1", 0.45, householdId) } returns null
        every { embeddingRepository.findBestCandidate(any(), "buffalo_s:w600k_mbf:v1", householdId) } returns
            EmbeddingMatch(candidateId, "Gabriel", 0.612f)
        every { outcomePublisher.publishFailed(capture(failedSlot)) } just runs
        every { liveEventPublisher.publishMeasurementFailed(any()) } just runs

        service.handleUnprofiledWeighIn(event)

        verify(exactly = 0) { measurementRepository.save(any()) }
        verify(exactly = 0) { unassignedMeasurementRepository.save(any()) }
        assertEquals(WeighInFailureReason.NO_PROFILE_MATCH, failedSlot.captured.reason)
        assertEquals(0.612f, failedSlot.captured.bestDistance)
        assertTrue(failedSlot.captured.retryAllowed)
    }

    @Test
    fun `unmatched weigh-in on attempt 3 queues unassigned measurement and broadcasts SSE event`() {
        val event = sampleEvent(attempt = 3)
        val failedSlot = slot<MeasurementFailedEvent>()
        val unassignedSlot = slot<UnassignedMeasurementEvent>()
        val candidateId = UUID.randomUUID()

        every { embeddingRepository.findClosestMatch(any(), "buffalo_s:w600k_mbf:v1", 0.45, householdId) } returns null
        every { embeddingRepository.findBestCandidate(any(), "buffalo_s:w600k_mbf:v1", householdId) } returns
            EmbeddingMatch(candidateId, "Gabriel", 0.58f)
        every { unassignedMeasurementRepository.save(any()) } answers { firstArg() }
        every { liveEventPublisher.publishMeasurementUnassigned(capture(unassignedSlot)) } just runs
        every { outcomePublisher.publishFailed(capture(failedSlot)) } just runs
        every { liveEventPublisher.publishMeasurementFailed(any()) } just runs

        service.handleUnprofiledWeighIn(event)

        verify(exactly = 1) { unassignedMeasurementRepository.save(any()) }
        assertEquals(candidateId, unassignedSlot.captured.candidateProfileId)
        assertEquals(BigDecimal("78.65"), unassignedSlot.captured.weightKg)
        assertEquals(WeighInFailureReason.NO_PROFILE_MATCH, failedSlot.captured.reason)
        assertFalse(failedSlot.captured.retryAllowed)
    }

    @Test
    fun `model version mismatch publishes MODEL_VERSION_MISMATCH with retryAllowed false`() {
        val event = sampleEvent(modelVersion = "legacy:v0")
        val failedSlot = slot<MeasurementFailedEvent>()

        every { outcomePublisher.publishFailed(capture(failedSlot)) } just runs
        every { liveEventPublisher.publishMeasurementFailed(any()) } just runs

        service.handleUnprofiledWeighIn(event)

        verify(exactly = 0) { embeddingRepository.findClosestMatch(any(), any(), any(), any()) }
        assertEquals(WeighInFailureReason.MODEL_VERSION_MISMATCH, failedSlot.captured.reason)
        assertFalse(failedSlot.captured.retryAllowed)
    }

    @Test
    fun `invalid weight publishes INVALID_PAYLOAD with retryAllowed false`() {
        val event = sampleEvent(weightKg = BigDecimal("-5.00"))
        val failedSlot = slot<MeasurementFailedEvent>()

        every { outcomePublisher.publishFailed(capture(failedSlot)) } just runs
        every { liveEventPublisher.publishMeasurementFailed(any()) } just runs

        service.handleUnprofiledWeighIn(event)

        assertEquals(WeighInFailureReason.INVALID_PAYLOAD, failedSlot.captured.reason)
        assertFalse(failedSlot.captured.retryAllowed)
    }

    @Test
    fun `iomt telemetry persists all metrics and dual-writes WEIGHT_KG into profile_measurement`() {
        val profileId = UUID.randomUUID()
        val iomtSlot = slot<IomtTelemetryRecordedEvent>()
        val event = IomtTelemetryEvent(
            schemaVersion = "2.0",
            correlationId = UUID.randomUUID().toString(),
            clusterSlug = "home-main",
            moduleId = "esp32s3-station-01",
            attempt = 1,
            measuredAt = Instant.parse("2026-11-28T20:15:30Z"),
            identity = IdentityAssertion(
                modality = "face_embedding",
                modelVersion = "buffalo_s:w600k_mbf:v1",
                vector = DomainModelsTest.normalizedVector(512, 4)
            ),
            metrics = listOf(
                IomtMetricReading("WEIGHT_KG", 75.4, "kg"),
                IomtMetricReading("SPO2_PCT", 98.5, "%")
            )
        )

        every {
            embeddingRepository.findClosestMatch(any(), "buffalo_s:w600k_mbf:v1", 0.45, householdId)
        } returns EmbeddingMatch(profileId, "Gabriel", 0.12f)
        every { healthMetricRepository.saveAll(any()) } answers { firstArg() }
        every { measurementRepository.save(any()) } answers { firstArg() }
        every { outcomePublisher.publishIomtProfiled(capture(iomtSlot)) } just runs
        every { liveEventPublisher.publishIomtTelemetryRecorded(any()) } just runs
        every { liveEventPublisher.publishMeasurementRecorded(any()) } just runs

        service.handleIomtTelemetry(event)

        verify(exactly = 1) { healthMetricRepository.saveAll(match { it.size == 2 }) }
        verify(exactly = 1) { measurementRepository.save(any()) }
        assertEquals(2, iomtSlot.captured.metrics.size)
        assertEquals(profileId, iomtSlot.captured.profileId)
    }

    private fun sampleEvent(
        attempt: Int = 1,
        weightKg: BigDecimal = BigDecimal("78.65"),
        modelVersion: String = "buffalo_s:w600k_mbf:v1"
    ): UnprofiledWeighInEvent = UnprofiledWeighInEvent(
        schemaVersion = "1.0",
        correlationId = UUID.randomUUID().toString(),
        deviceId = "sim-webcam-01",
        attempt = attempt,
        weightKg = weightKg,
        measuredAt = Instant.parse("2026-11-28T20:15:30Z"),
        modelVersion = modelVersion,
        embedding = DomainModelsTest.normalizedVector(512, 2)
    )
}
