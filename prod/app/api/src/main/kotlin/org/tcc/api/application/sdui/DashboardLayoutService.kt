package org.tcc.api.application.sdui

import com.fasterxml.jackson.databind.ObjectMapper
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.tcc.api.domain.exception.ConflictException
import org.tcc.api.domain.exception.ResourceNotFoundException
import org.tcc.api.domain.sdui.DashboardLayout
import org.tcc.api.domain.sdui.DashboardLayoutRepository
import java.time.Instant
import java.util.UUID

private val sduiObjectMapper = ObjectMapper()

data class CreateDashboardLayoutRequest(
    @field:NotBlank @field:Size(max = 64) val slug: String,
    @field:NotBlank @field:Size(max = 120) val title: String,
    @field:Size(max = 48) val vertical: String = "generic",
    @field:Size(max = 64) val clusterSlug: String? = null,
    @field:Size(max = 16) val schemaVersion: String = "1.0",
    @field:NotBlank val layoutJson: String
)

data class UpdateDashboardLayoutRequest(
    @field:Size(min = 1, max = 120) val title: String? = null,
    @field:Size(max = 48) val vertical: String? = null,
    @field:Size(max = 64) val clusterSlug: String? = null,
    val layoutJson: String? = null
)

data class DashboardLayoutResponse(
    val id: UUID,
    val slug: String,
    val title: String,
    val vertical: String,
    val clusterSlug: String?,
    val schemaVersion: String,
    val version: Int,
    val layoutJson: String,
    val createdAt: Instant,
    val updatedAt: Instant
) {
    companion object {
        fun from(layout: DashboardLayout): DashboardLayoutResponse = DashboardLayoutResponse(
            id = layout.id,
            slug = layout.slug,
            title = layout.title,
            vertical = layout.vertical,
            clusterSlug = layout.clusterSlug,
            schemaVersion = layout.schemaVersion,
            version = layout.version,
            layoutJson = layout.layoutJson,
            createdAt = layout.createdAt,
            updatedAt = layout.updatedAt
        )
    }
}

@Service
class DashboardLayoutService(
    private val repository: DashboardLayoutRepository
) {
    @Transactional(readOnly = true)
    fun listLayouts(householdId: UUID, vertical: String? = null): List<DashboardLayoutResponse> =
        repository.findAllByHouseholdId(householdId, vertical).map(DashboardLayoutResponse::from)

    @Transactional(readOnly = true)
    fun getLayout(householdId: UUID, slug: String): DashboardLayoutResponse {
        val normalized = slug.trim().lowercase()
        val found = repository.findByHouseholdIdAndSlug(householdId, normalized)
            ?: throw ResourceNotFoundException("Dashboard layout not found with slug: $normalized")
        return DashboardLayoutResponse.from(found)
    }

    @Transactional
    fun createLayout(householdId: UUID, request: CreateDashboardLayoutRequest): DashboardLayoutResponse {
        val normalized = request.slug.trim().lowercase()
        if (repository.findByHouseholdIdAndSlug(householdId, normalized) != null) {
            throw ConflictException("Dashboard layout already exists with slug: $normalized")
        }
        validateJsonObject(request.layoutJson)
        val saved = repository.save(
            DashboardLayout.create(
                householdId = householdId,
                slug = normalized,
                title = request.title,
                vertical = request.vertical,
                clusterSlug = request.clusterSlug,
                schemaVersion = request.schemaVersion,
                layoutJson = request.layoutJson
            )
        )
        return DashboardLayoutResponse.from(saved)
    }

    @Transactional
    fun updateLayout(
        householdId: UUID,
        slug: String,
        request: UpdateDashboardLayoutRequest
    ): DashboardLayoutResponse {
        val normalized = slug.trim().lowercase()
        val existing = repository.findByHouseholdIdAndSlug(householdId, normalized)
            ?: throw ResourceNotFoundException("Dashboard layout not found with slug: $normalized")
        if (request.layoutJson != null) {
            validateJsonObject(request.layoutJson)
        }
        val updated = repository.save(
            existing.copy(
                title = request.title?.trim()?.takeIf { it.isNotEmpty() } ?: existing.title,
                vertical = request.vertical?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: existing.vertical,
                clusterSlug = request.clusterSlug?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: existing.clusterSlug,
                layoutJson = request.layoutJson?.trim()?.takeIf { it.isNotEmpty() } ?: existing.layoutJson,
                version = existing.version + 1,
                updatedAt = Instant.now()
            )
        )
        return DashboardLayoutResponse.from(updated)
    }

    @Transactional
    fun deleteLayout(householdId: UUID, slug: String) {
        val normalized = slug.trim().lowercase()
        val existing = repository.findByHouseholdIdAndSlug(householdId, normalized)
            ?: throw ResourceNotFoundException("Dashboard layout not found with slug: $normalized")
        repository.deleteById(existing.id)
    }

    private fun validateJsonObject(raw: String) {
        val node = try {
            sduiObjectMapper.readTree(raw)
        } catch (ex: Exception) {
            throw IllegalArgumentException("layoutJson must be valid JSON: ${ex.message}")
        }
        require(node != null && node.isObject) { "layoutJson must be a JSON object." }
    }
}
