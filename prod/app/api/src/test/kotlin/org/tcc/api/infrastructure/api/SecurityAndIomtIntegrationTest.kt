package org.tcc.api.infrastructure.api

import com.fasterxml.jackson.databind.ObjectMapper
import jakarta.servlet.http.Cookie
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.annotation.DirtiesContext
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.tcc.api.application.device.DeviceService
import org.tcc.api.application.device.dto.DeviceStatusPayload
import org.tcc.api.application.weighin.WeighInOrchestrationService
import org.tcc.api.domain.DomainModelsTest
import org.tcc.api.domain.embedding.Embedding
import org.tcc.api.domain.embedding.EmbeddingRepository
import org.tcc.api.domain.event.UnprofiledWeighInEvent
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.utility.DockerImageName
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureObservability
@ActiveProfiles("test")
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SecurityAndIomtIntegrationTest {

    companion object {
        private val pgVectorImage = DockerImageName.parse("pgvector/pgvector:pg17")
            .asCompatibleSubstituteFor("postgres")

        @Container
        @JvmStatic
        val postgres: PostgreSQLContainer<*> = PostgreSQLContainer(pgVectorImage)
            .withDatabaseName("smart_scale_phase5_test")
            .withUsername("test")
            .withPassword("test")

        @DynamicPropertySource
        @JvmStatic
        fun registerProperties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
            registry.add("app.mqtt.enabled") { "false" }
        }
    }

    @Autowired
    lateinit var mockMvc: MockMvc

    @Autowired
    lateinit var objectMapper: ObjectMapper

    @Autowired
    lateinit var deviceService: DeviceService

    @Autowired
    lateinit var weighInOrchestrationService: WeighInOrchestrationService

    @Autowired
    lateinit var embeddingRepository: EmbeddingRepository

    @Test
    fun `end-to-end auth, refresh rotation, household isolation, RBAC, unassigned claim, health metrics, and prometheus`() {
        // 1. Unauthenticated request blocked with 401
        mockMvc.perform(get("/api/profiles"))
            .andExpect(status().isUnauthorized)

        // 2. First user registers -> ADMIN on Default Household + HttpOnly refresh cookie
        val regAdminResult = mockMvc.perform(
            post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"email":"admin@home.local","password":"Password123!"}""")
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.accessToken").isNotEmpty)
            .andExpect(jsonPath("$.user.role").value("ADMIN"))
            .andExpect(jsonPath("$.user.householdName").value("Default Household"))
            .andReturn()

        val adminBody = objectMapper.readTree(regAdminResult.response.contentAsString)
        val adminToken = adminBody["accessToken"].asText()
        val firstRefreshCookie = extractRefreshCookie(regAdminResult.response.getHeaders(HttpHeaders.SET_COOKIE))
        assertNotNull(firstRefreshCookie)

        // 3. Login + /api/auth/me work cleanly
        mockMvc.perform(
            post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"email":"admin@home.local","password":"Password123!"}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.accessToken").isNotEmpty)
            .andExpect(jsonPath("$.user.email").value("admin@home.local"))

        mockMvc.perform(
            get("/api/auth/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $adminToken")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.email").value("admin@home.local"))
            .andExpect(jsonPath("$.role").value("ADMIN"))

        // 4. Refresh rotates token; re-using old token returns 401
        val refreshResult = mockMvc.perform(
            post("/api/auth/refresh")
                .cookie(Cookie("refresh_token", firstRefreshCookie!!))
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.accessToken").isNotEmpty)
            .andReturn()

        val rotatedRefreshCookie = extractRefreshCookie(refreshResult.response.getHeaders(HttpHeaders.SET_COOKIE))
        assertNotNull(rotatedRefreshCookie)
        assertTrue(rotatedRefreshCookie != firstRefreshCookie)

        mockMvc.perform(
            post("/api/auth/refresh")
                .cookie(Cookie("refresh_token", firstRefreshCookie))
        )
            .andExpect(status().isUnauthorized)

        // 5. Register MEMBER in default household (no householdName) + ADMIN in separate household ("Clinic B")
        val memberResult = mockMvc.perform(
            post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"email":"member@home.local","password":"Password123!"}""")
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.user.role").value("MEMBER"))
            .andReturn()
        val memberToken = objectMapper.readTree(memberResult.response.contentAsString)["accessToken"].asText()

        val clinicAdminResult = mockMvc.perform(
            post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"email":"doctor@clinic-b.local","password":"Password123!","householdName":"Clinic B"}""")
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.user.role").value("ADMIN"))
            .andExpect(jsonPath("$.user.householdName").value("Clinic B"))
            .andReturn()
        val clinicToken = objectMapper.readTree(clinicAdminResult.response.contentAsString)["accessToken"].asText()

        // 6. Create profile in Default Household and verify Clinic B gets 404 (household isolation)
        val profileResult = mockMvc.perform(
            post("/api/profiles")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $adminToken")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"Gabriel"}""")
        )
            .andExpect(status().isCreated)
            .andReturn()
        val profileId = objectMapper.readTree(profileResult.response.contentAsString)["id"].asText()

        mockMvc.perform(
            get("/api/profiles/$profileId")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $clinicToken")
        )
            .andExpect(status().isNotFound)

        // 7. Device RBAC: register device via status, MEMBER can GET, MEMBER gets 403 on PUT, ADMIN gets 200 on PUT
        deviceService.handleDeviceStatus(
            deviceId = "esp32s3-bath-01",
            clusterSlug = "home-main",
            payload = DeviceStatusPayload(
                status = "online",
                deviceType = "esp32s3",
                firmwareVersion = "2.1.0"
            )
        )

        mockMvc.perform(
            get("/api/devices")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $memberToken")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].deviceId").value("esp32s3-bath-01"))
            .andExpect(jsonPath("$[0].status").value("online"))

        mockMvc.perform(
            put("/api/devices/esp32s3-bath-01")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $memberToken")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"displayName":"Master Bath Scale"}""")
        )
            .andExpect(status().isForbidden)

        mockMvc.perform(
            put("/api/devices/esp32s3-bath-01")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $adminToken")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"displayName":"Master Bath Scale"}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.displayName").value("Master Bath Scale"))

        mockMvc.perform(
            get("/api/clusters")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $adminToken")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].slug").value("home-main"))
            .andExpect(jsonPath("$[0].deviceCount").value(1))

        // 8. Unassigned measurement queue -> claim -> verify persisted in profile_measurement and health_metric
        weighInOrchestrationService.handleUnprofiledWeighIn(
            UnprofiledWeighInEvent(
                schemaVersion = "1.0",
                correlationId = UUID.randomUUID().toString(),
                deviceId = "esp32s3-bath-01",
                attempt = 3,
                weightKg = BigDecimal("77.45"),
                measuredAt = Instant.parse("2026-11-28T08:00:00Z"),
                modelVersion = "buffalo_s:w600k_mbf:v1",
                embedding = DomainModelsTest.normalizedVector(512, 11)
            )
        )

        val unassignedListResult = mockMvc.perform(
            get("/api/measurements/unassigned")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $adminToken")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].weightKg").value(77.45))
            .andReturn()
        val unassignedId = objectMapper.readTree(unassignedListResult.response.contentAsString)[0]["id"].asText()

        // Cross-household claim must be 404
        mockMvc.perform(
            post("/api/measurements/unassigned/$unassignedId/claim")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $clinicToken")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"profileId":"$profileId"}""")
        )
            .andExpect(status().isNotFound)

        // Claim by Default Household member succeeds -> 201
        mockMvc.perform(
            post("/api/measurements/unassigned/$unassignedId/claim")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $memberToken")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"profileId":"$profileId"}""")
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.profileId").value(profileId))
            .andExpect(jsonPath("$.weightKg").value(77.45))

        // Queue is now empty; queue another and verify DELETE discards it cleanly
        mockMvc.perform(
            get("/api/measurements/unassigned")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $adminToken")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.length()").value(0))

        weighInOrchestrationService.handleUnprofiledWeighIn(
            UnprofiledWeighInEvent(
                schemaVersion = "1.0",
                correlationId = UUID.randomUUID().toString(),
                deviceId = "esp32s3-bath-01",
                attempt = 3,
                weightKg = BigDecimal("61.10"),
                measuredAt = Instant.parse("2026-11-28T08:05:00Z"),
                modelVersion = "buffalo_s:w600k_mbf:v1",
                embedding = DomainModelsTest.normalizedVector(512, 12)
            )
        )
        val secondUnassignedRes = mockMvc.perform(
            get("/api/measurements/unassigned")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $adminToken")
        )
            .andExpect(status().isOk)
            .andReturn()
        val secondUnassignedId = objectMapper.readTree(secondUnassignedRes.response.contentAsString)[0]["id"].asText()

        mockMvc.perform(
            delete("/api/measurements/unassigned/$secondUnassignedId")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $adminToken")
        )
            .andExpect(status().isNoContent)

        // 9. Multi-metric health metrics API + dual-written WEIGHT_KG present
        mockMvc.perform(
            post("/api/metrics")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $adminToken")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"profileId":"$profileId","metricType":"SPO2_PCT","value":99.0,"unit":"%"}""")
        )
            .andExpect(status().isCreated)

        val metricsResult = mockMvc.perform(
            get("/api/metrics/by-profile/$profileId")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $adminToken")
        )
            .andExpect(status().isOk)
            .andReturn()
        val metricTypes = objectMapper.readTree(metricsResult.response.contentAsString)
            .map { it["metricType"].asText() }
            .toSet()
        assertEquals(setOf("WEIGHT_KG", "SPO2_PCT"), metricTypes)

        // 10. SSE ticket & single-use validation
        val ticketRes = mockMvc.perform(
            post("/api/auth/sse-ticket")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $adminToken")
        )
            .andExpect(status().isOk)
            .andReturn()
        val sseTicket = objectMapper.readTree(ticketRes.response.contentAsString)["ticket"].asText()

        mockMvc.perform(
            get("/api/events/stream")
                .param("ticket", sseTicket)
                .accept(MediaType.TEXT_EVENT_STREAM)
        )
            .andExpect(status().isOk)

        // 11. Logout revokes refresh token
        mockMvc.perform(
            post("/api/auth/logout")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $adminToken")
                .cookie(Cookie("refresh_token", rotatedRefreshCookie!!))
        )
            .andExpect(status().isNoContent)

        mockMvc.perform(
            post("/api/auth/refresh")
                .cookie(Cookie("refresh_token", rotatedRefreshCookie))
        )
            .andExpect(status().isUnauthorized)

        // 12. Trigger a matched weigh-in and verify Prometheus exposes all Smart Scale metrics
        val enrolledVector = DomainModelsTest.normalizedVector(512, 3)
        embeddingRepository.save(
            Embedding.create(UUID.fromString(profileId), enrolledVector, "buffalo_s:w600k_mbf:v1", 0.96f)
        )
        weighInOrchestrationService.handleUnprofiledWeighIn(
            UnprofiledWeighInEvent(
                schemaVersion = "1.0",
                correlationId = UUID.randomUUID().toString(),
                deviceId = "esp32s3-bath-01",
                attempt = 1,
                weightKg = BigDecimal("77.20"),
                measuredAt = Instant.now().minusSeconds(1),
                modelVersion = "buffalo_s:w600k_mbf:v1",
                embedding = enrolledVector
            )
        )

        val prometheusBody = mockMvc.perform(get("/actuator/prometheus"))
            .andExpect(status().isOk)
            .andReturn()
            .response
            .contentAsString

        assertTrue(prometheusBody.contains("smartscale_weighin_total"), "Missing smartscale_weighin_total")
        assertTrue(prometheusBody.contains("smartscale_weighin_latency_seconds"), "Missing weigh-in latency timer")
        assertTrue(prometheusBody.contains("smartscale_vector_search_duration_seconds"), "Missing vector search timer")
        assertTrue(prometheusBody.contains("smartscale_active_sse_subscribers"), "Missing SSE subscribers gauge")
    }

    private fun extractRefreshCookie(setCookieHeaders: List<String>): String? =
        setCookieHeaders.firstNotNullOfOrNull { header ->
            val part = header.split(";").firstOrNull()?.trim() ?: return@firstNotNullOfOrNull null
            if (part.startsWith("refresh_token=")) part.removePrefix("refresh_token=") else null
        }
}
