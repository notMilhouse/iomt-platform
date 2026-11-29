package org.tcc.api.infrastructure.api

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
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
import org.tcc.api.application.embedding.dto.EmbeddingMatchResponse
import org.tcc.api.application.embedding.dto.EmbeddingResponse
import org.tcc.api.application.embedding.dto.SearchEmbeddingRequest
import org.tcc.api.infrastructure.security.AuthenticatedUser
import java.util.UUID

@RestController
@RequestMapping("/api")
@Tag(name = "Embeddings", description = "Facial embedding enrollment and biometric similarity search")
class EmbeddingController(
    private val embeddingService: EmbeddingService
) {

    @PostMapping(
        path = ["/profiles/{profileId}/embeddings"],
        consumes = [MediaType.MULTIPART_FORM_DATA_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE]
    )
    @Operation(summary = "Upload a face photo, extract its 512-d embedding, and enroll it for the profile")
    fun enrollEmbedding(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable profileId: UUID,
        @RequestParam("file") file: MultipartFile
    ): ResponseEntity<EmbeddingResponse> {
        val response = embeddingService.enrollFromImage(profileId, file, user.householdId)
        return ResponseEntity.status(HttpStatus.CREATED).body(response)
    }

    @GetMapping("/profiles/{profileId}/embeddings")
    @Operation(summary = "List enrolled facial embeddings metadata for a profile")
    fun listProfileEmbeddings(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable profileId: UUID
    ): ResponseEntity<List<EmbeddingResponse>> =
        ResponseEntity.ok(embeddingService.listByProfile(profileId, user.householdId))

    @PostMapping("/embeddings/search")
    @Operation(summary = "Search for the closest matching household profile using a 512-d cosine vector")
    fun searchEmbedding(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @Valid @RequestBody request: SearchEmbeddingRequest
    ): ResponseEntity<EmbeddingMatchResponse> =
        ResponseEntity.ok(embeddingService.searchByVector(request, user.householdId))

    @DeleteMapping("/embeddings/{id}")
    @Operation(summary = "Delete a single enrolled embedding")
    fun deleteEmbedding(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable id: UUID
    ): ResponseEntity<Void> {
        embeddingService.deleteEmbedding(id, user.householdId)
        return ResponseEntity.noContent().build()
    }
}
