package org.tcc.api.infrastructure.inference

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.io.ByteArrayResource
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException
import org.tcc.api.domain.embedding.Embedding
import org.tcc.api.domain.embedding.EmbeddingExtractor

@Component
class HttpEmbeddingExtractor(
    restClientBuilder: RestClient.Builder,
    private val objectMapper: ObjectMapper,
    @Value("\${app.inference.base-url:http://localhost:8000}")
    baseUrl: String,
    @Value("\${app.inference.connect-timeout-ms:5000}")
    connectTimeoutMs: Int,
    @Value("\${app.inference.read-timeout-ms:15000}")
    readTimeoutMs: Int
) : EmbeddingExtractor {

    private val restClient: RestClient = restClientBuilder
        .baseUrl(baseUrl.trimEnd('/'))
        .requestFactory(
            SimpleClientHttpRequestFactory().apply {
                setConnectTimeout(connectTimeoutMs)
                setReadTimeout(readTimeoutMs)
            }
        )
        .build()

    override fun extract(imageBytes: ByteArray, filename: String, contentType: String?): FloatArray {
        val resource = object : ByteArrayResource(imageBytes) {
            override fun getFilename(): String = filename
        }

        val partHeaders = HttpHeaders()
        val mediaType = contentType
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { MediaType.parseMediaType(it) }.getOrNull() }
            ?: MediaType.APPLICATION_OCTET_STREAM
        partHeaders.contentType = mediaType

        val body = LinkedMultiValueMap<String, Any>()
        body.add("file", HttpEntity(resource, partHeaders))

        val response = try {
            restClient.post()
                .uri("/v1/embeddings/extract")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .accept(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(ExtractEmbeddingApiResponse::class.java)
        } catch (ex: RestClientResponseException) {
            val apiError = parseErrorBody(ex.responseBodyAsString)
            throw EmbeddingExtractionException(
                statusCode = ex.statusCode,
                errorCode = apiError?.code ?: "INFERENCE_ERROR",
                message = apiError?.detail ?: ex.message ?: "Face inference service returned an error",
                cause = ex
            )
        } catch (ex: RestClientException) {
            throw EmbeddingExtractionException(
                statusCode = HttpStatus.BAD_GATEWAY,
                errorCode = "INFERENCE_UNAVAILABLE",
                message = "Unable to reach face inference service",
                cause = ex
            )
        } ?: throw EmbeddingExtractionException(
            statusCode = HttpStatus.BAD_GATEWAY,
            errorCode = "EMPTY_INFERENCE_RESPONSE",
            message = "Face inference service returned an empty body"
        )

        val vector = response.embedding.toFloatArray()
        if (vector.size != Embedding.VECTOR_DIMENSION) {
            throw EmbeddingExtractionException(
                statusCode = HttpStatus.BAD_GATEWAY,
                errorCode = "INVALID_EMBEDDING_DIMENSION",
                message = "Expected ${Embedding.VECTOR_DIMENSION}-d embedding, received ${vector.size}-d"
            )
        }
        return vector
    }

    private fun parseErrorBody(rawBody: String?): InferenceErrorBody? {
        if (rawBody.isNullOrBlank()) return null
        return runCatching {
            objectMapper.readValue(rawBody, InferenceErrorBody::class.java)
        }.getOrNull()
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private data class ExtractEmbeddingApiResponse(
        val embedding: List<Float>,
        val dimension: Int = Embedding.VECTOR_DIMENSION
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    private data class InferenceErrorBody(
        val code: String? = null,
        val detail: String? = null
    )
}
