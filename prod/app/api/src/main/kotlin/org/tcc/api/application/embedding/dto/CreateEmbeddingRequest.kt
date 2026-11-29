package org.tcc.api.application.embedding.dto

import org.springframework.web.multipart.MultipartFile
import java.util.UUID

data class CreateEmbeddingRequest(
    val profileId: UUID,
    val image: MultipartFile
)
