package org.tcc.api.infrastructure.inference

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference

class HttpEmbeddingExtractorTest {

    private lateinit var server: HttpServer
    private lateinit var objectMapper: ObjectMapper
    private val lastRequestBody = AtomicReference<String>("")

    @BeforeEach
    fun setUp() {
        objectMapper = ObjectMapper().registerKotlinModule()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.start()
    }

    @AfterEach
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun `extract posts multipart file and returns 512-d float vector`() {
        val expected = FloatArray(512).also { it[3] = 1.0f }
        server.createContext("/v1/embeddings/extract") { exchange ->
            lastRequestBody.set(exchange.requestBody.readBytes().decodeToString())
            val responseJson = objectMapper.writeValueAsBytes(
                mapOf(
                    "embedding" to expected.toList(),
                    "dimension" to 512,
                    "modelVersion" to "buffalo_s:w600k_mbf:v1",
                    "detectionConfidence" to 0.95,
                    "faceBbox" to listOf(10, 10, 110, 110),
                    "processingTimeMs" to 42
                )
            )
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, responseJson.size.toLong())
            exchange.responseBody.use { it.write(responseJson) }
        }

        val extractor = HttpEmbeddingExtractor(
            restClientBuilder = RestClient.builder(),
            objectMapper = objectMapper,
            baseUrl = "http://127.0.0.1:${server.address.port}",
            connectTimeoutMs = 3000,
            readTimeoutMs = 3000
        )

        val actual = extractor.extract(
            imageBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()),
            filename = "portrait.jpg",
            contentType = "image/jpeg"
        )

        assertEquals(512, actual.size)
        assertEquals(1.0f, actual[3])
        assertTrue(lastRequestBody.get().contains("name=\"file\"; filename=\"portrait.jpg\""))
    }

    @Test
    fun `extract propagates 422 inference error details`() {
        server.createContext("/v1/embeddings/extract") { exchange ->
            exchange.requestBody.readBytes()
            val errorJson = objectMapper.writeValueAsBytes(
                mapOf(
                    "code" to "NO_FACE_DETECTED",
                    "detail" to "No face detected in image."
                )
            )
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(422, errorJson.size.toLong())
            exchange.responseBody.use { it.write(errorJson) }
        }

        val extractor = HttpEmbeddingExtractor(
            restClientBuilder = RestClient.builder(),
            objectMapper = objectMapper,
            baseUrl = "http://127.0.0.1:${server.address.port}",
            connectTimeoutMs = 3000,
            readTimeoutMs = 3000
        )

        val ex = assertThrows<EmbeddingExtractionException> {
            extractor.extract(
                imageBytes = byteArrayOf(1, 2, 3),
                filename = "blank.jpg",
                contentType = "image/jpeg"
            )
        }

        assertEquals(422, ex.statusCode.value())
        assertEquals("NO_FACE_DETECTED", ex.errorCode)
        assertEquals("No face detected in image.", ex.message)
    }
}
