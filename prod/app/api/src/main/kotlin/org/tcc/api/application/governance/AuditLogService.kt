package org.tcc.api.application.governance

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.tcc.api.domain.governance.AuditEntry
import org.tcc.api.domain.governance.AuditEntryRepository
import java.time.Instant
import java.util.UUID

data class AuditEntryResponse(
    val id: UUID,
    val actorId: String,
    val actorRole: String,
    val action: String,
    val resourceType: String,
    val resourceId: String?,
    val detailsJson: String,
    val createdAt: Instant
) {
    companion object {
        fun from(entry: AuditEntry): AuditEntryResponse = AuditEntryResponse(
            id = entry.id,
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

@Service
class AuditLogService(
    private val repository: AuditEntryRepository
) {
    @Transactional
    fun record(
        householdId: UUID,
        actorId: String,
        actorRole: String,
        action: String,
        resourceType: String,
        resourceId: String? = null,
        detailsJson: String = "{}"
    ): AuditEntryResponse {
        val saved = repository.save(
            AuditEntry.record(
                householdId = householdId,
                actorId = actorId,
                actorRole = actorRole,
                action = action,
                resourceType = resourceType,
                resourceId = resourceId,
                detailsJson = detailsJson
            )
        )
        return AuditEntryResponse.from(saved)
    }

    @Transactional(readOnly = true)
    fun query(
        householdId: UUID,
        action: String? = null,
        resourceType: String? = null,
        from: Instant? = null,
        to: Instant? = null,
        limit: Int = 200
    ): List<AuditEntryResponse> =
        repository.findByHouseholdId(householdId, action, resourceType, from, to, limit.coerceIn(1, 1000))
            .map(AuditEntryResponse::from)
}
