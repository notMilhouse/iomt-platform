package org.tcc.api.infrastructure.api

import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import org.tcc.api.application.embedding.EmbeddingService
import org.tcc.api.application.embedding.dto.CreateEmbeddingRequest
import org.tcc.api.application.embedding.dto.EmbeddingMatchResponse
import org.tcc.api.application.embedding.dto.EmbeddingResponse
import org.tcc.api.application.embedding.dto.SearchEmbeddingRequest
import java.util.UUID

@RestController
@RequestMapping("/api/embeddings")
class EmbeddingController(
    private val embeddingService: EmbeddingService
) {

    @PostMapping(
        consumes = [MediaType.MULTIPART_FORM_DATA_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE]
    )
    fun createEmbedding(
        @RequestParam("profileId") profileId: UUID,
        @RequestParam("image") image: MultipartFile
    ): ResponseEntity<EmbeddingResponse> {
        val request = CreateEmbeddingRequest(
            profileId = profileId,
            image = image
        )
        val created = embeddingService.createEmbedding(request)
        return ResponseEntity.status(HttpStatus.CREATED).body(created)
    }

    @GetMapping
    fun getAllEmbeddings(): ResponseEntity<List<EmbeddingResponse>> {
        return ResponseEntity.ok(embeddingService.getAllEmbeddings())
    }

    @GetMapping("/{id}")
    fun getEmbeddingById(@PathVariable id: UUID): ResponseEntity<EmbeddingResponse> {
        val embedding = embeddingService.getEmbeddingById(id)
        return embedding?.let { ResponseEntity.ok(it) }
            ?: ResponseEntity.notFound().build()
    }

    @GetMapping("/by-profile/{profileId}")
    fun getEmbeddingsByProfile(@PathVariable profileId: UUID): ResponseEntity<List<EmbeddingResponse>> {
        return ResponseEntity.ok(embeddingService.getEmbeddingsByProfileId(profileId))
    }

    @PostMapping("/search")
    fun searchByEmbedding(
        @Valid @RequestBody request: SearchEmbeddingRequest
    ): ResponseEntity<EmbeddingMatchResponse> {
        val match = embeddingService.searchByEmbedding(request)
        return match?.let { ResponseEntity.ok(it) }
            ?: ResponseEntity.notFound().build()
    }

    @DeleteMapping("/{id}")
    fun deleteEmbedding(@PathVariable id: UUID): ResponseEntity<Void> {
        return if (embeddingService.deleteById(id)) {
            ResponseEntity.noContent().build()
        } else {
            ResponseEntity.notFound().build()
        }
    }
}
