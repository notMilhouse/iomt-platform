package org.tcc.api.infrastructure.inference

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import org.tcc.api.domain.DomainModelsTest
import org.tcc.api.domain.exception.FaceExtractionException
import org.tcc.api.domain.exception.InferenceServiceUnavailableException

class HttpEmbeddingExtractorAdapterTest {

    private val objectMapper = jacksonObjectMapper()

    @Test
    fun `extract parses 200 OK response into ExtractedEmbedding`() {
        val builder = RestClient.builder().baseUrl("http://face-inference:8000")
        val server = MockRestServiceServer.bindTo(builder).build()
        val adapter = HttpEmbeddingExtractorAdapter(builder.build(), objectMapper)

        val vector = DomainModelsTest.normalizedVector(512, 1).toList()
        val body = objectMapper.writeValueAsString(
            mapOf(
                "embedding" to vector,
                "dimension" to 512,
                "modelVersion" to "buffalo_s:w600k_mbf:v1",
                "detectionConfidence" to 0.94,
                "processingTimeMs" to 62
            )
        )

        server.expect(requestTo("http://face-inference:8000/v1/embeddings/extract"))
            .andExpect(method(HttpMethod.POST))
            .andRespond(withSuccess(body, MediaType.APPLICATION_JSON))

        val result = adapter.extract(byteArrayOf(1, 2, 3), "portrait.jpg", "image/jpeg")

        assertEquals(512, result.embedding.size)
        assertEquals("buffalo_s:w600k_mbf:v1", result.modelVersion)
        assertEquals(0.94f, result.detectionConfidence)
        server.verify()
    }

    @Test
    fun `extract maps 422 response into FaceExtractionException with machine-readable code`() {
        val builder = RestClient.builder().baseUrl("http://face-inference:8000")
        val server = MockRestServiceServer.bindTo(builder).build()
        val adapter = HttpEmbeddingExtractorAdapter(builder.build(), objectMapper)

        val body = """{"code":"MULTIPLE_FACES_DETECTED","detail":"Multiple faces detected in image."}"""
        server.expect(requestTo("http://face-inference:8000/v1/embeddings/extract"))
            .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY).contentType(MediaType.APPLICATION_JSON).body(body))

        val ex = assertThrows(FaceExtractionException::class.java) {
            adapter.extract(byteArrayOf(1, 2, 3), "group.jpg", "image/jpeg")
        }

        assertEquals("MULTIPLE_FACES_DETECTED", ex.errorCode)
        assertEquals("Multiple faces detected in image.", ex.message)
    }

    @Test
    fun `extract maps 5xx response into InferenceServiceUnavailableException`() {
        val builder = RestClient.builder().baseUrl("http://face-inference:8000")
        val server = MockRestServiceServer.bindTo(builder).build()
        val adapter = HttpEmbeddingExtractorAdapter(builder.build(), objectMapper)

        server.expect(requestTo("http://face-inference:8000/v1/embeddings/extract"))
            .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR))

        assertThrows(InferenceServiceUnavailableException::class.java) {
            adapter.extract(byteArrayOf(1, 2, 3), "portrait.jpg", "image/jpeg")
        }
    }
}
