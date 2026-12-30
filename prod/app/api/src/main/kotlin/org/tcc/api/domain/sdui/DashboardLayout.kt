package org.tcc.api.domain.sdui

import java.time.Instant
import java.util.UUID

data class DashboardLayout(
    val id: UUID,
    val householdId: UUID,
    val clusterSlug: String?,
    val slug: String,
    val title: String,
    val vertical: String,
    val schemaVersion: String = "1.0",
    val version: Int = 1,
    val layoutJson: String,
    val createdAt: Instant,
    val updatedAt: Instant
) {
    init {
        require(slug.isNotBlank() && slug.length <= 64) { "Layout slug must be 1..64 characters." }
        require(title.isNotBlank() && title.length <= 120) { "Layout title must be 1..120 characters." }
        require(vertical.isNotBlank() && vertical.length <= 48) { "Vertical must be 1..48 characters." }
        require(layoutJson.isNotBlank()) { "Layout JSON must not be blank." }
        require(version >= 1) { "Version must be >= 1." }
    }

    companion object {
        fun create(
            householdId: UUID,
            slug: String,
            title: String,
            vertical: String = "generic",
            clusterSlug: String? = null,
            schemaVersion: String = "1.0",
            layoutJson: String,
            now: Instant = Instant.now()
        ): DashboardLayout = DashboardLayout(
            id = UUID.randomUUID(),
            householdId = householdId,
            clusterSlug = clusterSlug?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
            slug = slug.trim().lowercase(),
            title = title.trim(),
            vertical = vertical.trim().lowercase(),
            schemaVersion = schemaVersion.trim().ifBlank { "1.0" },
            version = 1,
            layoutJson = layoutJson.trim(),
            createdAt = now,
            updatedAt = now
        )
    }
}

interface DashboardLayoutRepository {
    fun save(layout: DashboardLayout): DashboardLayout
    fun findByHouseholdIdAndSlug(householdId: UUID, slug: String): DashboardLayout?
    fun findAllByHouseholdId(householdId: UUID, vertical: String? = null): List<DashboardLayout>
    fun deleteById(id: UUID)
}
