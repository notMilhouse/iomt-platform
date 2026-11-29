package org.tcc.api.infrastructure.mqtt

import com.fasterxml.jackson.databind.ObjectMapper
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.annotation.DirtiesContext
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.tcc.api.application.device.DeviceService
import org.tcc.api.domain.auth.Household
import org.tcc.api.domain.embedding.Embedding
import org.tcc.api.domain.embedding.EmbeddingRepository
import org.tcc.api.domain.measurement.MeasurementRepository
import org.tcc.api.domain.metric.HealthMetric
import org.tcc.api.domain.metric.HealthMetricRepository
import org.tcc.api.domain.profile.Profile
import org.tcc.api.domain.profile.ProfileRepository
import org.tcc.api.domain.unassigned.UnassignedMeasurementRepository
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
    lateinit var healthMetricRepository: HealthMetricRepository

    @Autowired
    lateinit var unassignedMeasurementRepository: UnassignedMeasurementRepository

    @Autowired
    lateinit var deviceService: DeviceService

    @Autowired
    lateinit var objectMapper: ObjectMapper

    @Test
    fun `MQTT handles smartscale v1 weigh-ins, device status birth and LWT, unassigned queueing, and iomt v1 multi-metric telemetry`() {
        val deviceId = "sim-webcam-test-01"
        val moduleId = "esp32s3-clinic-01"
        val clusterSlug = "ward-a"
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
        val iomtProfiledQueue = ArrayBlockingQueue<String>(5)

        edgeClient.subscribe("smartscale/v1/devices/$deviceId/measurements/profiled", 1) { _, msg ->
            profiledQueue.offer(String(msg.payload))
        }
        edgeClient.subscribe("smartscale/v1/devices/$deviceId/measurements/failed", 1) { _, msg ->
            failedQueue.offer(String(msg.payload))
        }
        edgeClient.subscribe("iomt/v1/clusters/$clusterSlug/modules/$moduleId/telemetry/profiled", 1) { _, msg ->
            iomtProfiledQueue.offer(String(msg.payload))
        }

        try {
            // 1. Device status birth + LWT offline upsert
            val birthPayload = objectMapper.writeValueAsString(
                mapOf(
                    "status" to "online",
                    "displayName" to "Webcam Scale Test",
                    "deviceType" to "simulator",
                    "firmwareVersion" to "1.2.0"
                )
            )
            edgeClient.publish(
                "smartscale/v1/devices/$deviceId/status",
                MqttMessage(birthPayload.toByteArray()).apply { qos = 1 }
            )

            waitUntil {
                deviceService.listDevices(Household.DEFAULT_HOUSEHOLD_ID)
                    .any { it.deviceId == deviceId && it.status == "online" && it.firmwareVersion == "1.2.0" }
            }

            edgeClient.publish(
                "smartscale/v1/devices/$deviceId/status",
                MqttMessage("offline".toByteArray()).apply { qos = 1 }
            )

            waitUntil {
                deviceService.listDevices(Household.DEFAULT_HOUSEHOLD_ID)
                    .any { it.deviceId == deviceId && it.status == "offline" }
            }

            // 2. smartscale/v1 matched weigh-in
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
            assertEquals(
                1,
                healthMetricRepository.findByProfileId(profile.id, HealthMetric.TYPE_WEIGHT_KG).size
            )

            // 3. smartscale/v1 unmatched attempt 3 -> queued in unassigned_measurement
            val failCorrelationId = UUID.randomUUID().toString()
            val failPayload = objectMapper.writeValueAsString(
                mapOf(
                    "schemaVersion" to "1.0",
                    "correlationId" to failCorrelationId,
                    "deviceId" to deviceId,
                    "attempt" to 3,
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
            assertFalse(failedNode["retryAllowed"].asBoolean())
            assertTrue(failedNode["bestDistance"].asDouble() > 0.45)

            val unassigned = unassignedMeasurementRepository.findAllByHouseholdId(Household.DEFAULT_HOUSEHOLD_ID)
            assertEquals(1, unassigned.size)
            assertEquals(BigDecimal("81.20"), unassigned[0].weightKg)
            assertEquals(profile.id, unassigned[0].candidateProfileId)

            // 4. iomt/v1 multi-metric telemetry ingestion
            val iomtCorrelationId = UUID.randomUUID().toString()
            val iomtPayload = objectMapper.writeValueAsString(
                mapOf(
                    "schemaVersion" to "2.0",
                    "correlationId" to iomtCorrelationId,
                    "clusterId" to clusterSlug,
                    "moduleId" to moduleId,
                    "attempt" to 1,
                    "measuredAt" to Instant.parse("2026-11-28T20:20:00.000Z").toString(),
                    "identity" to mapOf(
                        "modality" to "face_embedding",
                        "modelVersion" to "buffalo_s:w600k_mbf:v1",
                        "vector" to enrolledVector.toList()
                    ),
                    "metrics" to listOf(
                        mapOf("type" to "WEIGHT_KG", "value" to 78.40, "unit" to "kg"),
                        mapOf("type" to "SPO2_PCT", "value" to 98.2, "unit" to "%"),
                        mapOf("type" to "BP_SYS_MMHG", "value" to 118.0, "unit" to "mmHg")
                    )
                )
            )
            edgeClient.publish(
                "iomt/v1/clusters/$clusterSlug/modules/$moduleId/telemetry/unprofiled",
                MqttMessage(iomtPayload.toByteArray()).apply { qos = 1 }
            )

            val iomtProfiledJson = iomtProfiledQueue.poll(10, TimeUnit.SECONDS)
            assertNotNull(iomtProfiledJson, "Expected iomt/v1 profiled response over MQTT within timeout")
            val iomtNode = objectMapper.readTree(iomtProfiledJson)
            assertEquals(iomtCorrelationId, iomtNode["correlationId"].asText())
            assertEquals(clusterSlug, iomtNode["clusterId"].asText())
            assertEquals(moduleId, iomtNode["moduleId"].asText())
            assertEquals(3, iomtNode["metrics"].size())

            val spo2Metrics = healthMetricRepository.findByProfileId(profile.id, "SPO2_PCT")
            assertEquals(1, spo2Metrics.size)
            assertEquals(98.2, spo2Metrics[0].metricValue, 0.001)
            assertEquals("face_embedding", spo2Metrics[0].matchModality)

            // Confirm WEIGHT_KG from iomt/v1 was also written to profile_measurement
            assertEquals(2, measurementRepository.findByProfileId(profile.id).size)
        } finally {
            if (edgeClient.isConnected) {
                edgeClient.disconnect()
            }
            edgeClient.close()
            unassignedMeasurementRepository.findAllByHouseholdId(Household.DEFAULT_HOUSEHOLD_ID)
                .forEach { unassignedMeasurementRepository.deleteById(it.id) }
            profileRepository.deleteById(profile.id)
        }
    }

    private fun waitUntil(timeoutMs: Long = 10_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(100)
        }
        assertTrue(condition(), "Condition was not met within ${timeoutMs}ms")
    }
}
