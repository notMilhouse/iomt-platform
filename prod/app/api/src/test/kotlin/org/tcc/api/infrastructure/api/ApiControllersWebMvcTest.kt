package org.tcc.api.infrastructure.api

import com.fasterxml.jackson.databind.ObjectMapper
import com.ninjasquad.springmockk.MockkBean
import io.mockk.every
import io.mockk.just
import io.mockk.runs
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter
import org.tcc.api.application.auth.AuthService
import org.tcc.api.application.device.DeviceService
import org.tcc.api.application.device.dto.DeviceResponse
import org.tcc.api.application.embedding.EmbeddingService
import org.tcc.api.application.embedding.dto.EmbeddingMatchResponse
import org.tcc.api.application.embedding.dto.EmbeddingResponse
import org.tcc.api.application.measurement.MeasurementService
import org.tcc.api.application.measurement.dto.MeasurementResponse
import org.tcc.api.application.metric.HealthMetricService
import org.tcc.api.application.metric.dto.HealthMetricResponse
import org.tcc.api.application.profile.ProfileService
import org.tcc.api.application.profile.dto.ProfileResponse
import org.tcc.api.application.unassigned.UnassignedMeasurementService
import org.tcc.api.application.unassigned.dto.UnassignedMeasurementResponse
import org.tcc.api.domain.DomainModelsTest
import org.tcc.api.domain.auth.AppUser
import org.tcc.api.domain.auth.Household
import org.tcc.api.domain.auth.UserRole
import org.tcc.api.domain.exception.FaceExtractionException
import org.tcc.api.domain.exception.InferenceServiceUnavailableException
import org.tcc.api.domain.exception.ResourceNotFoundException
import org.tcc.api.infrastructure.config.AuthProperties
import org.tcc.api.infrastructure.config.CorsConfig
import org.tcc.api.infrastructure.config.CorsProperties
import org.tcc.api.infrastructure.security.JwtAuthenticationFilter
import org.tcc.api.infrastructure.security.JwtService
import org.tcc.api.infrastructure.security.SecurityConfig
import org.tcc.api.infrastructure.security.SseTicketService
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

@WebMvcTest(
    controllers = [
        AuthController::class,
        ProfileController::class,
        EmbeddingController::class,
        MeasurementController::class,
        UnassignedMeasurementController::class,
        DeviceController::class,
        HealthMetricController::class,
        SseEventController::class
    ]
)
@Import(
    GlobalExceptionHandler::class,
    CorsConfig::class,
    CorsProperties::class,
    AuthProperties::class,
    JwtService::class,
    JwtAuthenticationFilter::class,
    SseTicketService::class,
    SecurityConfig::class
)
class ApiControllersWebMvcTest {

    @Autowired
    lateinit var mockMvc: MockMvc

    @Autowired
    lateinit var objectMapper: ObjectMapper

    @Autowired
    lateinit var jwtService: JwtService

    @MockkBean
    lateinit var authService: AuthService

    @MockkBean
    lateinit var profileService: ProfileService

    @MockkBean
    lateinit var embeddingService: EmbeddingService

    @MockkBean
    lateinit var measurementService: MeasurementService

    @MockkBean
    lateinit var unassignedMeasurementService: UnassignedMeasurementService

    @MockkBean
    lateinit var deviceService: DeviceService

    @MockkBean
    lateinit var healthMetricService: HealthMetricService

    @MockkBean
    lateinit var sseBroadcaster: SseBroadcaster

    private val householdId = Household.DEFAULT_HOUSEHOLD_ID

    private fun bearerToken(role: UserRole = UserRole.MEMBER): String {
        val user = AppUser(
            id = UUID.randomUUID(),
            householdId = householdId,
            email = "${role.name.lowercase()}@example.com",
            passwordHash = "hashed",
            role = role,
            enabled = true,
            createdAt = Instant.now()
        )
        return "Bearer ${jwtService.generateAccessToken(user)}"
    }

    @Test
    fun `unauthenticated requests to protected routes return 401 Unauthorized`() {
        mockMvc.perform(get("/api/profiles"))
            .andExpect(status().isUnauthorized)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))

        mockMvc.perform(get("/api/devices"))
            .andExpect(status().isUnauthorized)

        mockMvc.perform(get("/api/events/stream"))
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun `POST api profiles returns 201 Created for valid request and 400 ProblemDetail for blank name`() {
        val now = Instant.parse("2026-11-28T12:00:00Z")
        val id = UUID.randomUUID()
        val auth = bearerToken(UserRole.MEMBER)
        every { profileService.createProfile(any(), householdId) } returns ProfileResponse(id, "Gabriel", 0, 0, now, now)

        mockMvc.perform(
            post("/api/profiles")
                .header(HttpHeaders.AUTHORIZATION, auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"Gabriel"}""")
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").value(id.toString()))
            .andExpect(jsonPath("$.name").value("Gabriel"))

        mockMvc.perform(
            post("/api/profiles")
                .header(HttpHeaders.AUTHORIZATION, auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"   "}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.errors.name").exists())
    }

    @Test
    fun `GET api profiles id returns 404 ProblemDetail when profile does not exist`() {
        val missingId = UUID.randomUUID()
        every { profileService.getProfile(missingId, householdId) } throws ResourceNotFoundException("Profile not found")

        mockMvc.perform(
            get("/api/profiles/$missingId")
                .header(HttpHeaders.AUTHORIZATION, bearerToken())
        )
            .andExpect(status().isNotFound)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.title").value("Resource Not Found"))
    }

    @Test
    fun `POST api profiles profileId embeddings handles 201 Created, 422 FaceExtractionException, and 503`() {
        val profileId = UUID.randomUUID()
        val embeddingId = UUID.randomUUID()
        val now = Instant.parse("2026-11-28T12:05:00Z")
        val photo = MockMultipartFile("file", "face.jpg", "image/jpeg", byteArrayOf(10, 20, 30))
        val auth = bearerToken()

        every { embeddingService.enrollFromImage(profileId, any(), householdId) } returns EmbeddingResponse(
            id = embeddingId,
            profileId = profileId,
            modelVersion = "buffalo_s:w600k_mbf:v1",
            detectionConfidence = 0.95f,
            createdAt = now
        )

        mockMvc.perform(
            multipart("/api/profiles/$profileId/embeddings")
                .file(photo)
                .header(HttpHeaders.AUTHORIZATION, auth)
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").value(embeddingId.toString()))
            .andExpect(jsonPath("$.modelVersion").value("buffalo_s:w600k_mbf:v1"))
            .andExpect(jsonPath("$.detectionConfidence").value(0.95))

        every { embeddingService.enrollFromImage(profileId, any(), householdId) } throws FaceExtractionException(
            errorCode = "NO_FACE_DETECTED",
            message = "No face with sufficient confidence was detected."
        )

        mockMvc.perform(
            multipart("/api/profiles/$profileId/embeddings")
                .file(photo)
                .header(HttpHeaders.AUTHORIZATION, auth)
        )
            .andExpect(status().isUnprocessableEntity)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(422))
            .andExpect(jsonPath("$.errorCode").value("NO_FACE_DETECTED"))

        every { embeddingService.enrollFromImage(profileId, any(), householdId) } throws InferenceServiceUnavailableException(
            "Inference service unreachable."
        )

        mockMvc.perform(
            multipart("/api/profiles/$profileId/embeddings")
                .file(photo)
                .header(HttpHeaders.AUTHORIZATION, auth)
        )
            .andExpect(status().isServiceUnavailable)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(503))
    }

    @Test
    fun `POST api embeddings search returns 200 match or 404 when no profile matches`() {
        val profileId = UUID.randomUUID()
        val vector = DomainModelsTest.normalizedVector(512, 0).toList()
        val payload = objectMapper.writeValueAsString(
            mapOf("embedding" to vector, "modelVersion" to "buffalo_s:w600k_mbf:v1")
        )
        val auth = bearerToken()

        every { embeddingService.searchByVector(any(), householdId) } returns EmbeddingMatchResponse(
            profileId = profileId,
            profileName = "Gabriel",
            cosineDistance = 0.14f
        )

        mockMvc.perform(
            post("/api/embeddings/search")
                .header(HttpHeaders.AUTHORIZATION, auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.profileId").value(profileId.toString()))
            .andExpect(jsonPath("$.profileName").value("Gabriel"))

        every { embeddingService.searchByVector(any(), householdId) } throws ResourceNotFoundException("No match")

        mockMvc.perform(
            post("/api/embeddings/search")
                .header(HttpHeaders.AUTHORIZATION, auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload)
        )
            .andExpect(status().isNotFound)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
    }

    @Test
    fun `measurement and unassigned endpoints create, list, claim, and delete cleanly`() {
        val profileId = UUID.randomUUID()
        val measurementId = UUID.randomUUID()
        val unassignedId = UUID.randomUUID()
        val now = Instant.parse("2026-11-28T13:00:00Z")
        val auth = bearerToken()
        val response = MeasurementResponse(
            id = measurementId,
            profileId = profileId,
            weightKg = BigDecimal("78.65"),
            sourceDeviceId = "manual",
            matchDistance = null,
            measuredAt = now,
            recordedAt = now
        )

        every { measurementService.createManualMeasurement(any(), householdId) } returns response
        every { measurementService.listAll(profileId, null, null, any(), householdId) } returns PageImpl(
            listOf(response),
            PageRequest.of(0, 20),
            1
        )
        every { measurementService.deleteMeasurement(measurementId, householdId) } just runs
        every { unassignedMeasurementService.listByHousehold(householdId) } returns listOf(
            UnassignedMeasurementResponse(
                id = unassignedId,
                deviceId = "esp32s3-01",
                weightKg = BigDecimal("78.65"),
                bestDistance = 0.52f,
                candidateProfileId = profileId,
                candidateProfileName = "Gabriel",
                measuredAt = now,
                recordedAt = now,
                expiresAt = now.plusSeconds(86400)
            )
        )
        every { unassignedMeasurementService.claim(householdId, unassignedId, profileId) } returns response

        mockMvc.perform(
            post("/api/measurements")
                .header(HttpHeaders.AUTHORIZATION, auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"profileId":"$profileId","weightKg":78.65}""")
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.weightKg").value(78.65))

        mockMvc.perform(
            get("/api/measurements")
                .header(HttpHeaders.AUTHORIZATION, auth)
                .param("profileId", profileId.toString())
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.content[0].id").value(measurementId.toString()))

        mockMvc.perform(
            get("/api/measurements/unassigned")
                .header(HttpHeaders.AUTHORIZATION, auth)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].id").value(unassignedId.toString()))

        mockMvc.perform(
            post("/api/measurements/unassigned/$unassignedId/claim")
                .header(HttpHeaders.AUTHORIZATION, auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"profileId":"$profileId"}""")
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").value(measurementId.toString()))

        mockMvc.perform(
            delete("/api/measurements/$measurementId")
                .header(HttpHeaders.AUTHORIZATION, auth)
        )
            .andExpect(status().isNoContent)
    }

    @Test
    fun `PUT api devices requires ADMIN role while GET allows MEMBER`() {
        val now = Instant.now()
        val clusterId = UUID.randomUUID()
        val device = DeviceResponse(
            id = UUID.randomUUID(),
            deviceId = "esp32s3-scale-01",
            displayName = "Bathroom Scale",
            deviceType = "esp32s3",
            clusterId = clusterId,
            clusterSlug = "home-main",
            clusterName = "Home Main",
            capabilities = emptyMap(),
            firmwareVersion = "2.0.0",
            status = "online",
            lastSeenAt = now,
            createdAt = now
        )
        every { deviceService.listDevices(householdId) } returns listOf(device)
        every { deviceService.updateDevice(householdId, "esp32s3-scale-01", any()) } returns device

        mockMvc.perform(
            get("/api/devices")
                .header(HttpHeaders.AUTHORIZATION, bearerToken(UserRole.MEMBER))
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].deviceId").value("esp32s3-scale-01"))

        mockMvc.perform(
            put("/api/devices/esp32s3-scale-01")
                .header(HttpHeaders.AUTHORIZATION, bearerToken(UserRole.MEMBER))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"displayName":"Updated Scale"}""")
        )
            .andExpect(status().isForbidden)

        mockMvc.perform(
            put("/api/devices/esp32s3-scale-01")
                .header(HttpHeaders.AUTHORIZATION, bearerToken(UserRole.ADMIN))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"displayName":"Updated Scale"}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.displayName").value("Bathroom Scale"))
    }

    @Test
    fun `POST api auth sse-ticket issues single-use ticket for GET api events stream`() {
        every { sseBroadcaster.register(householdId) } returns SseEmitter(0L)

        val ticketResult = mockMvc.perform(
            post("/api/auth/sse-ticket")
                .header(HttpHeaders.AUTHORIZATION, bearerToken(UserRole.MEMBER))
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.ticket").isNotEmpty)
            .andExpect(jsonPath("$.expiresInSeconds").value(30))
            .andReturn()

        val ticket = objectMapper.readTree(ticketResult.response.contentAsString)["ticket"].asText()

        mockMvc.perform(
            get("/api/events/stream")
                .param("ticket", ticket)
                .accept(MediaType.TEXT_EVENT_STREAM)
        )
            .andExpect(status().isOk)

        // Single-use ticket must be rejected on second use
        mockMvc.perform(
            get("/api/events/stream")
                .param("ticket", ticket)
                .accept(MediaType.TEXT_EVENT_STREAM)
        )
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun `health metrics endpoints create and list metrics by profile`() {
        val profileId = UUID.randomUUID()
        val metricId = UUID.randomUUID()
        val now = Instant.now()
        val metric = HealthMetricResponse(
            id = metricId,
            profileId = profileId,
            clusterId = null,
            sourceDeviceId = "manual",
            metricType = "SPO2_PCT",
            value = 98.5,
            unit = "%",
            matchModality = null,
            matchConfidence = null,
            metadata = emptyMap(),
            measuredAt = now,
            recordedAt = now
        )
        every { healthMetricService.createMetric(householdId, any()) } returns metric
        every { healthMetricService.listByProfile(householdId, profileId, "SPO2_PCT", null, null) } returns listOf(metric)

        val auth = bearerToken()
        mockMvc.perform(
            post("/api/metrics")
                .header(HttpHeaders.AUTHORIZATION, auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"profileId":"$profileId","metricType":"SPO2_PCT","value":98.5,"unit":"%"}""")
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.metricType").value("SPO2_PCT"))
            .andExpect(jsonPath("$.value").value(98.5))

        mockMvc.perform(
            get("/api/metrics/by-profile/$profileId")
                .header(HttpHeaders.AUTHORIZATION, auth)
                .param("metricType", "SPO2_PCT")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].value").value(98.5))
    }
}
