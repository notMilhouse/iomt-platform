package org.tcc.api.infrastructure.persistence.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.tcc.api.domain.governance.AuditEntry
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "audit_log")
class AuditEntryJPAEntity(
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    val id: UUID,

    @Column(name = "household_id", nullable = false, updatable = false)
    val householdId: UUID,

    @Column(name = "actor_id", nullable = false, updatable = false, length = 128)
    val actorId: String,

    @Column(name = "actor_role", nullable = false, updatable = false, length = 32)
    val actorRole: String,

    @Column(name = "action", nullable = false, updatable = false, length = 64)
    val action: String,

    @Column(name = "resource_type", nullable = false, updatable = false, length = 64)
    val resourceType: String,

    @Column(name = "resource_id", updatable = false, length = 128)
    val resourceId: String?,

    @Column(name = "details_json", nullable = false, updatable = false, columnDefinition = "text")
    val detailsJson: String,

    @Column(name = "created_at", nullable = false, updatable = false)
    val createdAt: Instant
) {
    fun toDomain(): AuditEntry = AuditEntry(
        id = id,
        householdId = householdId,
        actorId = actorId,
        actorRole = actorRole,
        action = action,
        resourceType = resourceType,
        resourceId = resourceId,
        detailsJson = detailsJson,
        createdAt = createdAt
    )

    companion object {
        fun fromDomain(entry: AuditEntry): AuditEntryJPAEntity = AuditEntryJPAEntity(
            id = entry.id,
            householdId = entry.householdId,
            actorId = entry.actorId,
            actorRole = entry.actorRole,
            action = entry.action,
            resourceType = entry.resourceType,
            resourceId = entry.resourceId,
            detailsJson = entry.detailsJson,
            createdAt = entry.createdAt
        )
    }
}
