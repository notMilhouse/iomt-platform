package org.tcc.api.domain.embedding

interface EmbeddingExtractor {
    fun extract(imageBytes: ByteArray, filename: String, contentType: String?): FloatArray
}
