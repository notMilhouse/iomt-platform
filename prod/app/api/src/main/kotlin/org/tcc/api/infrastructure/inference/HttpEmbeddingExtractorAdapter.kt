package org.tcc.api.infrastructure.inference

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.databind.ObjectMapper
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.core.io.ByteArrayResource
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.client.MultipartBodyBuilder
import org.springframework.stereotype.Component
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException
import org.tcc.api.domain.embedding.EmbeddingExtractorPort
import org.tcc.api.domain.embedding.ExtractedEmbedding
import org.tcc.api.domain.exception.FaceExtractionException
import org.tcc.api.domain.exception.InferenceServiceUnavailableException
import org.tcc.api.domain.exception.PayloadTooLargeException
import org.tcc.api.infrastructure.metrics.HubMetrics

@Component
class HttpEmbeddingExtractorAdapter(
    @Qualifier("inferenceRestClient")
    private val restClient: RestClient,
    private val objectMapper: ObjectMapper,
    private val hubMetrics: HubMetrics = HubMetrics(SimpleMeterRegistry())
) : EmbeddingExtractorPort {

    private val logger = LoggerFactory.getLogger(javaClass)

    override fun extract(imageBytes: ByteArray, filename: String, contentType: String): ExtractedEmbedding {
        val safeFilename = filename.ifBlank { "upload.jpg" }
        val mediaType = runCatching { MediaType.parseMediaType(contentType) }
            .getOrDefault(MediaType.APPLICATION_OCTET_STREAM)

        val resource = object : ByteArrayResource(imageBytes) {
            override fun getFilename(): String = safeFilename
        }

        val bodyBuilder = MultipartBodyBuilder()
        bodyBuilder.part("file", resource, mediaType)

        val startNanos = System.nanoTime()
        return try {
            val response = restClient.post()
                .uri("/v1/embeddings/extract")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(bodyBuilder.build())
                .retrieve()
                .body(InferenceExtractResponse::class.java)
                ?: throw InferenceServiceUnavailableException("Face inference service returned an empty response.")

            hubMetrics.recordInferenceExtract("success", System.nanoTime() - startNanos)
            ExtractedEmbedding(
                embedding = response.embedding.toFloatArray(),
                dimension = response.dimension,
                modelVersion = response.modelVersion,
                detectionConfidence = response.detectionConfidence
            )
        } catch (ex: RestClientResponseException) {
            hubMetrics.recordInferenceExtract("error", System.nanoTime() - startNanos)
            handleHttpError(ex)
        } catch (ex: ResourceAccessException) {
            hubMetrics.recordInferenceExtract("error", System.nanoTime() - startNanos)
            logger.error("Face inference service unreachable: {}", ex.message)
            throw InferenceServiceUnavailableException(
                "Face inference service is currently unreachable. Please try again later.",
                ex
            )
        } catch (ex: RestClientException) {
            hubMetrics.recordInferenceExtract("error", System.nanoTime() - startNanos)
            logger.error("Unexpected error calling face inference service: {}", ex.message)
            throw InferenceServiceUnavailableException(
                "Face inference service encountered a communication error.",
                ex
            )
        }
    }

    private fun handleHttpError(ex: RestClientResponseException): Nothing {
        val statusCode = ex.statusCode.value()
        val parsedError = parseErrorBody(ex.responseBodyAsString)

        when (statusCode) {
            HttpStatus.UNPROCESSABLE_ENTITY.value() -> {
                val code = parsedError?.code ?: "FACE_EXTRACTION_FAILED"
                val detail = parsedError?.detail ?: "Face could not be extracted from the uploaded image."
                throw FaceExtractionException(code, detail)
            }
            HttpStatus.BAD_REQUEST.value() -> {
                val detail = parsedError?.detail ?: "Uploaded image is invalid or corrupted."
                throw IllegalArgumentException(detail)
            }
            HttpStatus.PAYLOAD_TOO_LARGE.value() -> {
                val detail = parsedError?.detail ?: "Uploaded image exceeds the maximum allowed size."
                throw PayloadTooLargeException(detail)
            }
            else -> {
                logger.error("Face inference service returned HTTP {}: {}", statusCode, ex.responseBodyAsString)
                throw InferenceServiceUnavailableException(
                    "Face inference service failed with status $statusCode.",
                    ex
                )
            }
        }
    }

    private fun parseErrorBody(rawBody: String?): InferenceErrorResponse? {
        if (rawBody.isNullOrBlank()) return null
        return runCatching {
            objectMapper.readValue(rawBody, InferenceErrorResponse::class.java)
        }.getOrNull()
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private data class InferenceExtractResponse(
        val embedding: List<Float>,
        val dimension: Int,
        val modelVersion: String,
        val detectionConfidence: Float
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    private data class InferenceErrorResponse(
        val code: String? = null,
        val detail: String? = null
    )
}
