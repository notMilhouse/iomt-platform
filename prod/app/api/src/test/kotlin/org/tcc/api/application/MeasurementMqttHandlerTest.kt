package org.tcc.api.application

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.tcc.api.application.embedding.EmbeddingService
import org.tcc.api.application.measurement.MeasurementService
import org.tcc.api.application.measurement.dto.MeasurementResponse
import org.tcc.api.application.profile.ProfileService
import org.tcc.api.application.profile.dto.ProfileResponse
import org.tcc.api.domain.embedding.EmbeddingMatch
import org.tcc.api.infrastructure.mqtt.FailedUnprofiledMeasurementPayload
import org.tcc.api.infrastructure.mqtt.MeasurementMqttHandler
import org.tcc.api.infrastructure.mqtt.MqttPublisher
import org.tcc.api.infrastructure.mqtt.MqttTopics
import org.tcc.api.infrastructure.mqtt.RegisteredProfiledMeasurementPayload
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

class MeasurementMqttHandlerTest {

    private lateinit var embeddingService: EmbeddingService
    private lateinit var measurementService: MeasurementService
    private lateinit var profileService: ProfileService
    private lateinit var mqttPublisher: MqttPublisher
    private lateinit var objectMapper: ObjectMapper
    private lateinit var handler: MeasurementMqttHandler

    @BeforeEach
    fun setUp() {
        embeddingService = mockk()
        measurementService = mockk()
        profileService = mockk()
        mqttPublisher = mockk(relaxed = true)
        objectMapper = ObjectMapper()
            .registerKotlinModule()
            .registerModule(JavaTimeModule())
        handler = MeasurementMqttHandler(
            embeddingService = embeddingService,
            measurementService = measurementService,
            profileService = profileService,
            mqttPublisher = mqttPublisher,
            objectMapper = objectMapper
        )
    }

    @Test
    fun `publishes MeasurementRegisteredProfiled when embedding matches profile`() {
        val profileId = UUID.randomUUID()
        val measurementId = UUID.randomUUID()
        val vector = unitVector(0)
        val measuredAt = Instant.parse("2026-01-15T10:30:00Z")
        val recordedAt = Instant.parse("2026-01-15T10:30:01Z")

        every { embeddingService.findBestMatch(any()) } returns EmbeddingMatch(profileId, 0.12)
        every { profileService.getProfileById(profileId) } returns ProfileResponse(profileId, "Ana Oliveira")
        every { measurementService.createMeasurement(any()) } returns MeasurementResponse(
            id = measurementId,
            value = BigDecimal("68.40"),
            profileId = profileId,
            measuredAt = measuredAt,
            recordedAt = recordedAt
        )

        val payloadJson = objectMapper.writeValueAsString(
            mapOf(
                "correlationId" to "corr-123",
                "weightKg" to 68.40,
                "measuredAt" to measuredAt.toString(),
                "embedding" to vector.toList()
            )
        )

        handler.handleRawMessage(payloadJson)

        val payloadSlot = slot<RegisteredProfiledMeasurementPayload>()
        verify(exactly = 1) {
            mqttPublisher.publish(MqttTopics.MEASUREMENT_REGISTERED_PROFILED, capture(payloadSlot))
        }
        assertEquals("corr-123", payloadSlot.captured.correlationId)
        assertEquals(profileId, payloadSlot.captured.profileId)
        assertEquals("Ana Oliveira", payloadSlot.captured.profileName)
        assertEquals(measurementId, payloadSlot.captured.measurementId)
        assertEquals(BigDecimal("68.40"), payloadSlot.captured.weightKg)
        assertEquals(0.12, payloadSlot.captured.cosineDistance)
        assertEquals(recordedAt, payloadSlot.captured.recordedAt)
    }

    @Test
    fun `publishes MeasurementFailedUnprofiled when no profile matches within threshold`() {
        val vector = unitVector(10)
        every { embeddingService.findBestMatch(any()) } returns null
        every { embeddingService.findNearestDistance(any()) } returns 0.78

        val payloadJson = objectMapper.writeValueAsString(
            mapOf(
                "correlationId" to "corr-nomatch",
                "weightValue" to 72.50,
                "embedding" to vector.toList()
            )
        )

        handler.handleRawMessage(payloadJson)

        val payloadSlot = slot<FailedUnprofiledMeasurementPayload>()
        verify(exactly = 1) {
            mqttPublisher.publish(MqttTopics.MEASUREMENT_FAILED_UNPROFILED, capture(payloadSlot))
        }
        assertEquals("corr-nomatch", payloadSlot.captured.correlationId)
        assertEquals("NO_PROFILE_MATCH", payloadSlot.captured.reason)
        assertEquals(0.78, payloadSlot.captured.bestDistance)
        assertTrue(payloadSlot.captured.retryAllowed)
    }

    @Test
    fun `publishes MeasurementFailedUnprofiled for malformed JSON`() {
        handler.handleRawMessage("{not-valid-json")

        val payloadSlot = slot<FailedUnprofiledMeasurementPayload>()
        verify(exactly = 1) {
            mqttPublisher.publish(MqttTopics.MEASUREMENT_FAILED_UNPROFILED, capture(payloadSlot))
        }
        assertNull(payloadSlot.captured.correlationId)
        assertEquals("INVALID_PAYLOAD", payloadSlot.captured.reason)
        assertFalse(payloadSlot.captured.retryAllowed)
    }

    @Test
    fun `publishes MeasurementFailedUnprofiled for non-positive weight`() {
        val payloadJson = objectMapper.writeValueAsString(
            mapOf(
                "correlationId" to "corr-bad-weight",
                "weightKg" to -5.0,
                "embedding" to unitVector(0).toList()
            )
        )

        handler.handleRawMessage(payloadJson)

        val payloadSlot = slot<FailedUnprofiledMeasurementPayload>()
        verify(exactly = 1) {
            mqttPublisher.publish(MqttTopics.MEASUREMENT_FAILED_UNPROFILED, capture(payloadSlot))
        }
        assertEquals("corr-bad-weight", payloadSlot.captured.correlationId)
        assertEquals("INVALID_WEIGHT", payloadSlot.captured.reason)
        assertFalse(payloadSlot.captured.retryAllowed)
    }

    @Test
    fun `publishes MeasurementFailedUnprofiled for wrong embedding dimension`() {
        val payloadJson = objectMapper.writeValueAsString(
            mapOf(
                "correlationId" to "corr-bad-vec",
                "weightKg" to 70.0,
                "embedding" to listOf(1.0, 0.0, 0.0)
            )
        )

        handler.handleRawMessage(payloadJson)

        val payloadSlot = slot<FailedUnprofiledMeasurementPayload>()
        verify(exactly = 1) {
            mqttPublisher.publish(MqttTopics.MEASUREMENT_FAILED_UNPROFILED, capture(payloadSlot))
        }
        assertEquals("corr-bad-vec", payloadSlot.captured.correlationId)
        assertEquals("INVALID_EMBEDDING", payloadSlot.captured.reason)
        assertTrue(payloadSlot.captured.retryAllowed)
    }

    private fun unitVector(axis: Int): FloatArray = FloatArray(512).also { it[axis] = 1.0f }
}
