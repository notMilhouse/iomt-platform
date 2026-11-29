package org.tcc.api.application.embedding.dto

import java.util.UUID

data class EmbeddingMatchResponse(
    val profileId: UUID,
    val distance: Double
)
