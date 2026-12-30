package org.tcc.api.infrastructure.api

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.tcc.api.application.governance.AuditEntryResponse
import org.tcc.api.application.governance.AuditLogService
import org.tcc.api.infrastructure.security.AuthenticatedUser
import java.time.Instant

@RestController
@RequestMapping("/api/governance")
@Tag(name = "Governance", description = "Append-only enterprise audit trail and compliance queries")
class GovernanceController(
    private val auditLogService: AuditLogService
) {

    @GetMapping("/audit-logs")
    @Operation(summary = "Query append-only audit log entries for the authenticated household")
    fun listAuditLogs(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestParam(required = false) action: String?,
        @RequestParam(required = false) resourceType: String?,
        @RequestParam(required = false) from: Instant?,
        @RequestParam(required = false) to: Instant?,
        @RequestParam(defaultValue = "200") limit: Int
    ): ResponseEntity<List<AuditEntryResponse>> =
        ResponseEntity.ok(
            auditLogService.query(user.householdId, action, resourceType, from, to, limit)
        )
}
