package org.tcc.api.application.embedding.dto

import java.util.UUID

data class EmbeddingResponse(
    val id: UUID,
    val profileId: UUID
)
