package org.tcc.api.application.weighin

import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.tcc.api.domain.DomainModelsTest
import org.tcc.api.domain.embedding.EmbeddingMatch
import org.tcc.api.domain.embedding.EmbeddingRepository
import org.tcc.api.domain.event.LiveEventPublisherPort
import org.tcc.api.domain.event.MeasurementFailedEvent
import org.tcc.api.domain.event.MeasurementRecordedEvent
import org.tcc.api.domain.event.UnprofiledWeighInEvent
import org.tcc.api.domain.event.WeighInFailureReason
import org.tcc.api.domain.event.WeighInOutcomePublisherPort
import org.tcc.api.domain.measurement.MeasurementRepository
import org.tcc.api.infrastructure.config.BiometricsProperties
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

class WeighInOrchestrationServiceTest {

    private val embeddingRepository: EmbeddingRepository = mockk()
    private val measurementRepository: MeasurementRepository = mockk()
    private val outcomePublisher: WeighInOutcomePublisherPort = mockk()
    private val liveEventPublisher: LiveEventPublisherPort = mockk()
    private val biometricsProperties = BiometricsProperties(
        maxCosineDistance = 0.45,
        activeModelVersion = "buffalo_s:w600k_mbf:v1",
        embeddingDimension = 512
    )

    private val service = WeighInOrchestrationService(
        embeddingRepository = embeddingRepository,
        measurementRepository = measurementRepository,
        weighInOutcomePublisher = outcomePublisher,
        liveEventPublisher = liveEventPublisher,
        biometricsProperties = biometricsProperties
    )

    @Test
    fun `matched weigh-in persists measurement and publishes MQTT profiled and SSE recorded events`() {
        val profileId = UUID.randomUUID()
        val event = sampleEvent()
        val mqttSlot = slot<MeasurementRecordedEvent>()
        val sseSlot = slot<MeasurementRecordedEvent>()

        every {
            embeddingRepository.findClosestMatch(any(), "buffalo_s:w600k_mbf:v1", 0.45)
        } returns EmbeddingMatch(profileId, "Gabriel", 0.21f)
        every { measurementRepository.save(any()) } answers { firstArg() }
        every { outcomePublisher.publishProfiled(capture(mqttSlot)) } just runs
        every { liveEventPublisher.publishMeasurementRecorded(capture(sseSlot)) } just runs

        service.handleUnprofiledWeighIn(event)

        verify(exactly = 1) { measurementRepository.save(any()) }
        assertEquals(profileId, mqttSlot.captured.profileId)
        assertEquals("Gabriel", mqttSlot.captured.profileName)
        assertEquals(BigDecimal("78.65"), mqttSlot.captured.weightKg)
        assertEquals(0.21f, mqttSlot.captured.cosineDistance)
        assertEquals(mqttSlot.captured, sseSlot.captured)
    }

    @Test
    fun `unmatched weigh-in publishes NO_PROFILE_MATCH with retryAllowed true and bestDistance`() {
        val event = sampleEvent()
        val failedSlot = slot<MeasurementFailedEvent>()

        every { embeddingRepository.findClosestMatch(any(), "buffalo_s:w600k_mbf:v1", 0.45) } returns null
        every { embeddingRepository.findBestDistance(any(), "buffalo_s:w600k_mbf:v1") } returns 0.612f
        every { outcomePublisher.publishFailed(capture(failedSlot)) } just runs
        every { liveEventPublisher.publishMeasurementFailed(any()) } just runs

        service.handleUnprofiledWeighIn(event)

        verify(exactly = 0) { measurementRepository.save(any()) }
        assertEquals(WeighInFailureReason.NO_PROFILE_MATCH, failedSlot.captured.reason)
        assertEquals(0.612f, failedSlot.captured.bestDistance)
        assertTrue(failedSlot.captured.retryAllowed)
    }

    @Test
    fun `model version mismatch publishes MODEL_VERSION_MISMATCH with retryAllowed false`() {
        val event = sampleEvent(modelVersion = "legacy:v0")
        val failedSlot = slot<MeasurementFailedEvent>()

        every { outcomePublisher.publishFailed(capture(failedSlot)) } just runs
        every { liveEventPublisher.publishMeasurementFailed(any()) } just runs

        service.handleUnprofiledWeighIn(event)

        verify(exactly = 0) { embeddingRepository.findClosestMatch(any(), any(), any()) }
        assertEquals(WeighInFailureReason.MODEL_VERSION_MISMATCH, failedSlot.captured.reason)
        assertFalse(failedSlot.captured.retryAllowed)
    }

    @Test
    fun `invalid weight or vector dimension publishes INVALID_PAYLOAD with retryAllowed false`() {
        val event = sampleEvent(weightKg = BigDecimal("-5.00"))
        val failedSlot = slot<MeasurementFailedEvent>()

        every { outcomePublisher.publishFailed(capture(failedSlot)) } just runs
        every { liveEventPublisher.publishMeasurementFailed(any()) } just runs

        service.handleUnprofiledWeighIn(event)

        assertEquals(WeighInFailureReason.INVALID_PAYLOAD, failedSlot.captured.reason)
        assertFalse(failedSlot.captured.retryAllowed)
    }

    private fun sampleEvent(
        weightKg: BigDecimal = BigDecimal("78.65"),
        modelVersion: String = "buffalo_s:w600k_mbf:v1"
    ): UnprofiledWeighInEvent = UnprofiledWeighInEvent(
        schemaVersion = "1.0",
        correlationId = UUID.randomUUID().toString(),
        deviceId = "sim-webcam-01",
        attempt = 1,
        weightKg = weightKg,
        measuredAt = Instant.parse("2026-11-28T20:15:30Z"),
        modelVersion = modelVersion,
        embedding = DomainModelsTest.normalizedVector(512, 2)
    )
}
