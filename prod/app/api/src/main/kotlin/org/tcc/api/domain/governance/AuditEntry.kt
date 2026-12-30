package org.tcc.api.domain.governance

import java.time.Instant
import java.util.UUID

data class AuditEntry(
    val id: UUID,
    val householdId: UUID,
    val actorId: String,
    val actorRole: String,
    val action: String,
    val resourceType: String,
    val resourceId: String?,
    val detailsJson: String = "{}",
    val createdAt: Instant
) {
    init {
        require(actorId.isNotBlank() && actorId.length <= 128) { "actorId must be 1..128 characters." }
        require(action.isNotBlank() && action.length <= 64) { "action must be 1..64 characters." }
        require(resourceType.isNotBlank() && resourceType.length <= 64) { "resourceType must be 1..64 characters." }
    }

    companion object {
        fun record(
            householdId: UUID,
            actorId: String,
            actorRole: String = "USER",
            action: String,
            resourceType: String,
            resourceId: String? = null,
            detailsJson: String = "{}",
            now: Instant = Instant.now()
        ): AuditEntry = AuditEntry(
            id = UUID.randomUUID(),
            householdId = householdId,
            actorId = actorId.trim(),
            actorRole = actorRole.trim().uppercase().ifBlank { "USER" },
            action = action.trim().uppercase(),
            resourceType = resourceType.trim().uppercase(),
            resourceId = resourceId?.trim()?.takeIf { it.isNotEmpty() },
            detailsJson = detailsJson.ifBlank { "{}" },
            createdAt = now
        )
    }
}

interface AuditEntryRepository {
    fun save(entry: AuditEntry): AuditEntry
    fun findByHouseholdId(
        householdId: UUID,
        action: String? = null,
        resourceType: String? = null,
        from: Instant? = null,
        to: Instant? = null,
        limit: Int = 200
    ): List<AuditEntry>
}
