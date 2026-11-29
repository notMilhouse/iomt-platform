package org.tcc.api.infrastructure.inference

import org.springframework.http.HttpStatusCode

class EmbeddingExtractionException(
    val statusCode: HttpStatusCode,
    val errorCode: String,
    override val message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause)
