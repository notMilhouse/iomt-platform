package org.tcc.api.infrastructure.persistence.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.tcc.api.domain.sdui.DashboardLayout
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "dashboard_layout")
class DashboardLayoutJPAEntity(
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    val id: UUID,

    @Column(name = "household_id", nullable = false)
    val householdId: UUID,

    @Column(name = "cluster_slug", length = 64)
    var clusterSlug: String?,

    @Column(name = "slug", nullable = false, length = 64)
    val slug: String,

    @Column(name = "title", nullable = false, length = 120)
    var title: String,

    @Column(name = "vertical", nullable = false, length = 48)
    var vertical: String,

    @Column(name = "schema_version", nullable = false, length = 16)
    var schemaVersion: String,

    @Column(name = "version", nullable = false)
    var version: Int,

    @Column(name = "layout_json", nullable = false, columnDefinition = "text")
    var layoutJson: String,

    @Column(name = "created_at", nullable = false, updatable = false)
    val createdAt: Instant,

    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant
) {
    fun toDomain(): DashboardLayout = DashboardLayout(
        id = id,
        householdId = householdId,
        clusterSlug = clusterSlug,
        slug = slug,
        title = title,
        vertical = vertical,
        schemaVersion = schemaVersion,
        version = version,
        layoutJson = layoutJson,
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    companion object {
        fun fromDomain(layout: DashboardLayout): DashboardLayoutJPAEntity = DashboardLayoutJPAEntity(
            id = layout.id,
            householdId = layout.householdId,
            clusterSlug = layout.clusterSlug,
            slug = layout.slug,
            title = layout.title,
            vertical = layout.vertical,
            schemaVersion = layout.schemaVersion,
            version = layout.version,
            layoutJson = layout.layoutJson,
            createdAt = layout.createdAt,
            updatedAt = layout.updatedAt
        )
    }
}
