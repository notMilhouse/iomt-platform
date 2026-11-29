package org.tcc.api.infrastructure.mqtt

import com.fasterxml.jackson.databind.ObjectMapper
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.annotation.DirtiesContext
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.tcc.api.domain.embedding.Embedding
import org.tcc.api.domain.embedding.EmbeddingRepository
import org.tcc.api.domain.measurement.MeasurementRepository
import org.tcc.api.domain.profile.Profile
import org.tcc.api.domain.profile.ProfileRepository
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.images.builder.Transferable
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.utility.DockerImageName
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MqttWeighInIntegrationTest {

    companion object {
        private val pgVectorImage = DockerImageName.parse("pgvector/pgvector:pg17")
            .asCompatibleSubstituteFor("postgres")

        @Container
        @JvmStatic
        val postgres: PostgreSQLContainer<*> = PostgreSQLContainer(pgVectorImage)
            .withDatabaseName("smart_scale_mqtt_test")
            .withUsername("test")
            .withPassword("test")

        @Container
        @JvmStatic
        val mosquitto: GenericContainer<*> = GenericContainer(DockerImageName.parse("eclipse-mosquitto:2.0"))
            .withExposedPorts(1883)
            .withCopyToContainer(
                Transferable.of("listener 1883\nallow_anonymous true\n"),
                "/mosquitto/config/mosquitto.conf"
            )
            .waitingFor(Wait.forListeningPort())

        @DynamicPropertySource
        @JvmStatic
        fun registerProperties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
            registry.add("app.mqtt.enabled") { "true" }
            registry.add("app.mqtt.broker-url") { "tcp://${mosquitto.host}:${mosquitto.getMappedPort(1883)}" }
            registry.add("app.mqtt.username") { "" }
            registry.add("app.mqtt.password") { "" }
        }

        private fun unitVector(index: Int): FloatArray {
            val arr = FloatArray(512)
            arr[index] = 1.0f
            val norm = sqrt(arr.sumOf { (it * it).toDouble() }).toFloat()
            return FloatArray(512) { arr[it] / norm }
        }
    }

    @Autowired
    lateinit var profileRepository: ProfileRepository

    @Autowired
    lateinit var embeddingRepository: EmbeddingRepository

    @Autowired
    lateinit var measurementRepository: MeasurementRepository

    @Autowired
    lateinit var objectMapper: ObjectMapper

    @Test
    fun `MQTT weigh-in routes matched measurement to profiled topic and unmatched measurement to failed topic`() {
        val deviceId = "sim-webcam-test-01"
        val profile = profileRepository.save(Profile.create("Gabriel"))
        val enrolledVector = unitVector(7)
        embeddingRepository.save(
            Embedding.create(profile.id, enrolledVector, "buffalo_s:w600k_mbf:v1", 0.95f)
        )

        val brokerUrl = "tcp://${mosquitto.host}:${mosquitto.getMappedPort(1883)}"
        val edgeClient = MqttClient(brokerUrl, "edge-test-${UUID.randomUUID()}", MemoryPersistence())
        edgeClient.connect(MqttConnectOptions().apply { isCleanSession = true })

        val profiledQueue = ArrayBlockingQueue<String>(5)
        val failedQueue = ArrayBlockingQueue<String>(5)

        edgeClient.subscribe("smartscale/v1/devices/$deviceId/measurements/profiled", 1) { _, msg ->
            profiledQueue.offer(String(msg.payload))
        }
        edgeClient.subscribe("smartscale/v1/devices/$deviceId/measurements/failed", 1) { _, msg ->
            failedQueue.offer(String(msg.payload))
        }

        try {
            // 1. Happy path: matching vector
            val matchCorrelationId = UUID.randomUUID().toString()
            val matchPayload = objectMapper.writeValueAsString(
                mapOf(
                    "schemaVersion" to "1.0",
                    "correlationId" to matchCorrelationId,
                    "deviceId" to deviceId,
                    "attempt" to 1,
                    "weightKg" to BigDecimal("78.65"),
                    "measuredAt" to Instant.parse("2026-11-28T20:15:30.120Z").toString(),
                    "modelVersion" to "buffalo_s:w600k_mbf:v1",
                    "embedding" to enrolledVector.toList()
                )
            )
            edgeClient.publish(
                "smartscale/v1/devices/$deviceId/measurements/unprofiled",
                MqttMessage(matchPayload.toByteArray()).apply { qos = 1 }
            )

            val profiledJson = profiledQueue.poll(10, TimeUnit.SECONDS)
            assertNotNull(profiledJson, "Expected profiled response over MQTT within timeout")
            val profiledNode = objectMapper.readTree(profiledJson)
            assertEquals(matchCorrelationId, profiledNode["correlationId"].asText())
            assertEquals(profile.id.toString(), profiledNode["profileId"].asText())
            assertEquals("Gabriel", profiledNode["profileName"].asText())
            assertEquals(78.65, profiledNode["weightKg"].asDouble(), 0.001)
            assertTrue(profiledNode["cosineDistance"].asDouble() < 0.01)

            val savedMeasurements = measurementRepository.findByProfileId(profile.id)
            assertEquals(1, savedMeasurements.size)
            assertEquals(deviceId, savedMeasurements[0].sourceDeviceId)

            // 2. Unmatched path: orthogonal vector
            val failCorrelationId = UUID.randomUUID().toString()
            val failPayload = objectMapper.writeValueAsString(
                mapOf(
                    "schemaVersion" to "1.0",
                    "correlationId" to failCorrelationId,
                    "deviceId" to deviceId,
                    "attempt" to 1,
                    "weightKg" to BigDecimal("81.20"),
                    "measuredAt" to Instant.parse("2026-11-28T20:16:00.000Z").toString(),
                    "modelVersion" to "buffalo_s:w600k_mbf:v1",
                    "embedding" to unitVector(200).toList()
                )
            )
            edgeClient.publish(
                "smartscale/v1/devices/$deviceId/measurements/unprofiled",
                MqttMessage(failPayload.toByteArray()).apply { qos = 1 }
            )

            val failedJson = failedQueue.poll(10, TimeUnit.SECONDS)
            assertNotNull(failedJson, "Expected failed response over MQTT within timeout")
            val failedNode = objectMapper.readTree(failedJson)
            assertEquals(failCorrelationId, failedNode["correlationId"].asText())
            assertEquals("NO_PROFILE_MATCH", failedNode["reason"].asText())
            assertTrue(failedNode["retryAllowed"].asBoolean())
            assertTrue(failedNode["bestDistance"].asDouble() > 0.45)

            // Confirm no additional measurement was persisted
            assertEquals(1, measurementRepository.findByProfileId(profile.id).size)
        } finally {
            if (edgeClient.isConnected) {
                edgeClient.disconnect()
            }
            edgeClient.close()
            profileRepository.deleteById(profile.id)
        }
    }
}
