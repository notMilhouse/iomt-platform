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
import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter
import org.tcc.api.application.embedding.EmbeddingService
import org.tcc.api.application.embedding.dto.EmbeddingMatchResponse
import org.tcc.api.application.embedding.dto.EmbeddingResponse
import org.tcc.api.application.measurement.MeasurementService
import org.tcc.api.application.measurement.dto.MeasurementResponse
import org.tcc.api.application.profile.ProfileService
import org.tcc.api.application.profile.dto.ProfileResponse
import org.tcc.api.domain.DomainModelsTest
import org.tcc.api.domain.exception.FaceExtractionException
import org.tcc.api.domain.exception.InferenceServiceUnavailableException
import org.tcc.api.domain.exception.ResourceNotFoundException
import org.tcc.api.infrastructure.config.CorsConfig
import org.tcc.api.infrastructure.config.CorsProperties
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

@WebMvcTest(
    controllers = [
        ProfileController::class,
        EmbeddingController::class,
        MeasurementController::class,
        SseEventController::class
    ]
)
@Import(GlobalExceptionHandler::class, CorsConfig::class, CorsProperties::class)
class ApiControllersWebMvcTest {

    @Autowired
    lateinit var mockMvc: MockMvc

    @Autowired
    lateinit var objectMapper: ObjectMapper

    @MockkBean
    lateinit var profileService: ProfileService

    @MockkBean
    lateinit var embeddingService: EmbeddingService

    @MockkBean
    lateinit var measurementService: MeasurementService

    @MockkBean
    lateinit var sseBroadcaster: SseBroadcaster

    @Test
    fun `POST api profiles returns 201 Created for valid request and 400 ProblemDetail for blank name`() {
        val now = Instant.parse("2026-11-28T12:00:00Z")
        val id = UUID.randomUUID()
        every { profileService.createProfile(any()) } returns ProfileResponse(id, "Gabriel", 0, 0, now, now)

        mockMvc.perform(
            post("/api/profiles")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"Gabriel"}""")
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").value(id.toString()))
            .andExpect(jsonPath("$.name").value("Gabriel"))

        mockMvc.perform(
            post("/api/profiles")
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
        every { profileService.getProfile(missingId) } throws ResourceNotFoundException("Profile not found")

        mockMvc.perform(get("/api/profiles/$missingId"))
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

        every { embeddingService.enrollFromImage(profileId, any()) } returns EmbeddingResponse(
            id = embeddingId,
            profileId = profileId,
            modelVersion = "buffalo_s:w600k_mbf:v1",
            detectionConfidence = 0.95f,
            createdAt = now
        )

        mockMvc.perform(multipart("/api/profiles/$profileId/embeddings").file(photo))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").value(embeddingId.toString()))
            .andExpect(jsonPath("$.modelVersion").value("buffalo_s:w600k_mbf:v1"))
            .andExpect(jsonPath("$.detectionConfidence").value(0.95))

        every { embeddingService.enrollFromImage(profileId, any()) } throws FaceExtractionException(
            errorCode = "NO_FACE_DETECTED",
            message = "No face with sufficient confidence was detected."
        )

        mockMvc.perform(multipart("/api/profiles/$profileId/embeddings").file(photo))
            .andExpect(status().isUnprocessableEntity)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(422))
            .andExpect(jsonPath("$.errorCode").value("NO_FACE_DETECTED"))

        every { embeddingService.enrollFromImage(profileId, any()) } throws InferenceServiceUnavailableException(
            "Inference service unreachable."
        )

        mockMvc.perform(multipart("/api/profiles/$profileId/embeddings").file(photo))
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

        every { embeddingService.searchByVector(any()) } returns EmbeddingMatchResponse(
            profileId = profileId,
            profileName = "Gabriel",
            cosineDistance = 0.14f
        )

        mockMvc.perform(
            post("/api/embeddings/search")
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.profileId").value(profileId.toString()))
            .andExpect(jsonPath("$.profileName").value("Gabriel"))

        every { embeddingService.searchByVector(any()) } throws ResourceNotFoundException("No match")

        mockMvc.perform(
            post("/api/embeddings/search")
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload)
        )
            .andExpect(status().isNotFound)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
    }

    @Test
    fun `measurement endpoints create, list paginated, and delete cleanly`() {
        val profileId = UUID.randomUUID()
        val measurementId = UUID.randomUUID()
        val now = Instant.parse("2026-11-28T13:00:00Z")
        val response = MeasurementResponse(
            id = measurementId,
            profileId = profileId,
            weightKg = BigDecimal("78.65"),
            sourceDeviceId = "manual",
            matchDistance = null,
            measuredAt = now,
            recordedAt = now
        )

        every { measurementService.createManualMeasurement(any()) } returns response
        every { measurementService.listAll(profileId, null, null, any()) } returns PageImpl(
            listOf(response),
            PageRequest.of(0, 20),
            1
        )
        every { measurementService.deleteMeasurement(measurementId) } just runs

        mockMvc.perform(
            post("/api/measurements")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"profileId":"$profileId","weightKg":78.65}""")
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.weightKg").value(78.65))

        mockMvc.perform(get("/api/measurements").param("profileId", profileId.toString()))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.content[0].id").value(measurementId.toString()))

        mockMvc.perform(delete("/api/measurements/$measurementId"))
            .andExpect(status().isNoContent)
    }

    @Test
    fun `GET api events stream opens SSE stream`() {
        every { sseBroadcaster.register() } returns SseEmitter(0L)

        mockMvc.perform(get("/api/events/stream").accept(MediaType.TEXT_EVENT_STREAM))
            .andExpect(status().isOk)
    }
}
