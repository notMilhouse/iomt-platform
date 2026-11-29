package org.tcc.api.domain.embedding

interface EmbeddingExtractorPort {
    fun extract(imageBytes: ByteArray, filename: String, contentType: String): ExtractedEmbedding
}
