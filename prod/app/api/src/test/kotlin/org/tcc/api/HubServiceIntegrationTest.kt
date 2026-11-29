package org.tcc.api

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.ninjasquad.springmockk.MockkBean
import io.mockk.every
import org.eclipse.paho.client.mqttv3.IMqttMessageListener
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
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.annotation.DirtiesContext
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.tcc.api.domain.embedding.EmbeddingExtractor
import org.tcc.api.infrastructure.mqtt.MqttTopics
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.utility.DockerImageName
import org.testcontainers.utility.MountableFile
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class HubServiceIntegrationTest {

    companion object {
        private fun resolveRepoFile(relativeFromApi: String, relativeFromRoot: String): Path {
            val fromApi = Path.of(relativeFromApi).normalize().toAbsolutePath()
            if (Files.exists(fromApi)) return fromApi
            val fromRoot = Path.of(relativeFromRoot).normalize().toAbsolutePath()
            if (Files.exists(fromRoot)) return fromRoot
            error("Could not locate test fixture at $fromApi or $fromRoot")
        }

        private val pgImage = DockerImageName.parse("pgvector/pgvector:pg17")
            .asCompatibleSubstituteFor("postgres")

        @Container
        @JvmStatic
        val postgres: PostgreSQLContainer<*> = PostgreSQLContainer(pgImage)
            .withDatabaseName("profile_measurements")
            .withUsername("tcc")
            .withPassword("tcc")
            .withCopyFileToContainer(
                MountableFile.forHostPath(resolveRepoFile("../db/migrations/01-database_drop.sql", "prod/app/db/migrations/01-database_drop.sql")),
                "/docker-entrypoint-initdb.d/01-database_drop.sql"
            )
            .withCopyFileToContainer(
                MountableFile.forHostPath(resolveRepoFile("../db/migrations/02-database_definition.sql", "prod/app/db/migrations/02-database_definition.sql")),
                "/docker-entrypoint-initdb.d/02-database_definition.sql"
            )
            .withCopyFileToContainer(
                MountableFile.forHostPath(resolveRepoFile("../db/migrations/03-seed_data.sql", "prod/app/db/migrations/03-seed_data.sql")),
                "/docker-entrypoint-initdb.d/03-seed_data.sql"
            )

        @Container
        @JvmStatic
        val mosquitto: GenericContainer<*> = GenericContainer(DockerImageName.parse("eclipse-mosquitto:2.0"))
            .withExposedPorts(1883)
            .withCopyFileToContainer(
                MountableFile.forHostPath(resolveRepoFile("../../fog/mosquitto.conf", "prod/fog/mosquitto.conf")),
                "/mosquitto/config/mosquitto.conf"
            )
            .waitingFor(Wait.forListeningPort().withStartupTimeout(Duration.ofSeconds(30)))

        @DynamicPropertySource
        @JvmStatic
        fun registerDynamicProperties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
            registry.add("spring.jpa.hibernate.ddl-auto") { "validate" }
            registry.add("app.mqtt.enabled") { "true" }
            registry.add("app.mqtt.broker-url") { "tcp://${mosquitto.host}:${mosquitto.getMappedPort(1883)}" }
            registry.add("app.mqtt.client-id") { "hub-service-it" }
            registry.add("app.biometrics.max-cosine-distance") { "0.45" }
        }
    }

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    @MockkBean
    private lateinit var embeddingExtractor: EmbeddingExtractor

    @Test
    fun `loads SQL init scripts and serves seeded profiles and descending measurements`() {
        val profilesResult = mockMvc.perform(get("/api/profiles"))
            .andExpect(status().isOk)
            .andReturn()
        val profiles = objectMapper.readTree(profilesResult.response.contentAsString)
        assertTrue(profiles.size() >= 5, "Expected at least 5 seeded profiles")

        val measurementsResult = mockMvc.perform(
            get("/api/measurements/by-profile/550e8400-e29b-41d4-a716-446655440001")
        )
            .andExpect(status().isOk)
            .andReturn()
        val measurements = objectMapper.readTree(measurementsResult.response.contentAsString)
        assertTrue(measurements.size() >= 13, "Expected seeded measurements for profile 0001")

        // Verify descending measuredAt order and response contract matching CRA dashboard
        val firstMeasuredAt = Instant.parse(measurements[0]["measuredAt"].asText())
        val secondMeasuredAt = Instant.parse(measurements[1]["measuredAt"].asText())
        assertTrue(firstMeasuredAt.isAfter(secondMeasuredAt))
        assertNotNull(measurements[0]["id"].asText())
        assertNotNull(measurements[0]["value"].decimalValue())
        assertNotNull(measurements[0]["recordedAt"].asText())
    }

    @Test
    fun `supports profile CRUD and validates blank names`() {
        mockMvc.perform(
            post("/api/profiles")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name": "   "}""")
        ).andExpect(status().isBadRequest)

        val createResult = mockMvc.perform(
            post("/api/profiles")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name": "Lucas Mendes"}""")
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.name").value("Lucas Mendes"))
            .andReturn()

        val id = objectMapper.readTree(createResult.response.contentAsString)["id"].asText()

        mockMvc.perform(
            put("/api/profiles/$id")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name": "Lucas M. Updated"}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.name").value("Lucas M. Updated"))

        mockMvc.perform(delete("/api/profiles/$id"))
            .andExpect(status().isNoContent)

        mockMvc.perform(get("/api/profiles/$id"))
            .andExpect(status().isNotFound)
    }

    @Test
    fun `enrolls face photo via multipart endpoint and performs pgvector cosine matching`() {
        val profileResult = mockMvc.perform(
            post("/api/profiles")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name": "Biometric User"}""")
        )
            .andExpect(status().isCreated)
            .andReturn()
        val profileId = objectMapper.readTree(profileResult.response.contentAsString)["id"].asText()

        val enrolledVector = unitVector(50)
        every { embeddingExtractor.extract(any(), any(), any()) } returns enrolledVector

        val imageFile = MockMultipartFile(
            "image",
            "face.jpg",
            MediaType.IMAGE_JPEG_VALUE,
            byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        )

        mockMvc.perform(
            multipart("/api/embeddings")
                .file(imageFile)
                .param("profileId", profileId)
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").isNotEmpty)
            .andExpect(jsonPath("$.profileId").value(profileId))

        // Close query vector (small perturbation along axis 51) -> cosine distance < 0.05
        val closeQuery = normalizedVector(mapOf(50 to 0.99f, 51 to 0.14f))
        val searchResult = mockMvc.perform(
            post("/api/embeddings/search")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf("featureVector" to closeQuery.toList())))
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.profileId").value(profileId))
            .andReturn()

        val distance = objectMapper.readTree(searchResult.response.contentAsString)["distance"].asDouble()
        assertTrue(distance < 0.05, "Expected cosine distance < 0.05, got $distance")

        // Orthogonal query vector along unused axis 200 -> cosine distance 1.0 > 0.45 -> 404
        val distantQuery = unitVector(200)
        mockMvc.perform(
            post("/api/embeddings/search")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(mapOf("featureVector" to distantQuery.toList())))
        )
            .andExpect(status().isNotFound)

        mockMvc.perform(delete("/api/profiles/$profileId"))
            .andExpect(status().isNoContent)
    }

    @Test
    fun `processes MQTT unprofiled measurements across the three thesis topics`() {
        val profileResult = mockMvc.perform(
            post("/api/profiles")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name": "MQTT Scale User"}""")
        )
            .andExpect(status().isCreated)
            .andReturn()
        val profileId = objectMapper.readTree(profileResult.response.contentAsString)["id"].asText()

        val enrolledVector = unitVector(120)
        every { embeddingExtractor.extract(any(), any(), any()) } returns enrolledVector

        val imageFile = MockMultipartFile(
            "image",
            "mqtt-face.jpg",
            MediaType.IMAGE_JPEG_VALUE,
            byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        )
        mockMvc.perform(
            multipart("/api/embeddings")
                .file(imageFile)
                .param("profileId", profileId)
        ).andExpect(status().isCreated)

        val brokerUrl = "tcp://${mosquitto.host}:${mosquitto.getMappedPort(1883)}"
        val testClient = MqttClient(brokerUrl, "edge-test-${UUID.randomUUID()}", MemoryPersistence())
        val connectOptions = MqttConnectOptions().apply {
            isCleanSession = true
            connectionTimeout = 10
        }
        testClient.connect(connectOptions)

        val registeredQueue = LinkedBlockingQueue<JsonNode>()
        val failedQueue = LinkedBlockingQueue<JsonNode>()

        try {
            testClient.subscribe(
                MqttTopics.MEASUREMENT_REGISTERED_PROFILED,
                1,
                IMqttMessageListener { _, msg ->
                    registeredQueue.offer(objectMapper.readTree(msg.payload))
                }
            )
            testClient.subscribe(
                MqttTopics.MEASUREMENT_FAILED_UNPROFILED,
                1,
                IMqttMessageListener { _, msg ->
                    failedQueue.offer(objectMapper.readTree(msg.payload))
                }
            )

            // 1. Matching unprofiled measurement -> MeasurementRegisteredProfiled + DB persistence
            val matchCorrelationId = "edge-match-${UUID.randomUUID()}"
            val matchVector = normalizedVector(mapOf(120 to 0.98f, 121 to 0.19f))
            val matchPayload = objectMapper.writeValueAsBytes(
                mapOf(
                    "correlationId" to matchCorrelationId,
                    "weightKg" to 74.35,
                    "measuredAt" to Instant.now().toString(),
                    "embedding" to matchVector.toList()
                )
            )
            testClient.publish(
                MqttTopics.MEASUREMENT_TAKEN_UNPROFILED,
                MqttMessage(matchPayload).apply { qos = 1 }
            )

            val registeredEvent = registeredQueue.poll(10, TimeUnit.SECONDS)
            assertNotNull(registeredEvent, "Expected MeasurementRegisteredProfiled MQTT event")
            assertEquals(matchCorrelationId, registeredEvent!!["correlationId"].asText())
            assertEquals(profileId, registeredEvent["profileId"].asText())
            assertEquals("MQTT Scale User", registeredEvent["profileName"].asText())
            assertEquals(BigDecimal("74.35"), registeredEvent["weightKg"].decimalValue())
            assertTrue(registeredEvent["cosineDistance"].asDouble() < 0.1)
            assertNotNull(registeredEvent["recordedAt"].asText())

            val measurementId = registeredEvent["measurementId"].asText()
            mockMvc.perform(get("/api/measurements/$measurementId"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.profileId").value(profileId))
                .andExpect(jsonPath("$.value").value(74.35))

            // 2. Non-matching unprofiled measurement -> MeasurementFailedUnprofiled
            val noMatchCorrelationId = "edge-nomatch-${UUID.randomUUID()}"
            val unknownVector = unitVector(333)
            val noMatchPayload = objectMapper.writeValueAsBytes(
                mapOf(
                    "correlationId" to noMatchCorrelationId,
                    "weightKg" to 61.10,
                    "measuredAt" to Instant.now().toString(),
                    "embedding" to unknownVector.toList()
                )
            )
            testClient.publish(
                MqttTopics.MEASUREMENT_TAKEN_UNPROFILED,
                MqttMessage(noMatchPayload).apply { qos = 1 }
            )

            val failedEvent = failedQueue.poll(10, TimeUnit.SECONDS)
            assertNotNull(failedEvent, "Expected MeasurementFailedUnprofiled MQTT event")
            assertEquals(noMatchCorrelationId, failedEvent!!["correlationId"].asText())
            assertEquals("NO_PROFILE_MATCH", failedEvent["reason"].asText())
            assertTrue(failedEvent["bestDistance"].asDouble() > 0.45)
            assertTrue(failedEvent["retryAllowed"].asBoolean())

            // 3. Invalid payload -> MeasurementFailedUnprofiled with retryAllowed=false
            testClient.publish(
                MqttTopics.MEASUREMENT_TAKEN_UNPROFILED,
                MqttMessage("invalid-json".toByteArray()).apply { qos = 1 }
            )

            val invalidEvent = failedQueue.poll(10, TimeUnit.SECONDS)
            assertNotNull(invalidEvent, "Expected MeasurementFailedUnprofiled for malformed JSON")
            assertEquals("INVALID_PAYLOAD", invalidEvent!!["reason"].asText())
            assertFalse(invalidEvent["retryAllowed"].asBoolean())
        } finally {
            if (testClient.isConnected) {
                testClient.disconnect()
            }
            testClient.close()
            mockMvc.perform(delete("/api/profiles/$profileId"))
                .andExpect(status().isNoContent)
        }
    }

    private fun unitVector(axis: Int): FloatArray = FloatArray(512).also { it[axis] = 1.0f }

    private fun normalizedVector(entries: Map<Int, Float>): FloatArray {
        val vec = FloatArray(512)
        var normSq = 0.0
        for ((idx, v) in entries) {
            vec[idx] = v
            normSq += v.toDouble() * v.toDouble()
        }
        val norm = sqrt(normSq).toFloat()
        for (i in vec.indices) {
            if (vec[i] != 0.0f) {
                vec[i] = vec[i] / norm
            }
        }
        return vec
    }
}
