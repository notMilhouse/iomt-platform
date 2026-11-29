package org.tcc.api.domain.embedding

import java.util.UUID

data class EmbeddingMatch(
    val profileId: UUID,
    val distance: Double
)
