package org.tcc.api.infrastructure.api

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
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
import org.tcc.api.application.automation.AutomationRuleResponse
import org.tcc.api.application.automation.AutomationRuleService
import org.tcc.api.application.automation.CreateAutomationRuleRequest
import org.tcc.api.application.automation.EvaluateRuleRequest
import org.tcc.api.application.governance.AuditLogService
import org.tcc.api.domain.automation.TriggeredAction
import org.tcc.api.infrastructure.security.AuthenticatedUser
import java.util.UUID

@RestController
@RequestMapping("/api/automation")
@Tag(name = "Automation", description = "Threshold rules engine and triggered action evaluation")
class AutomationController(
    private val service: AutomationRuleService,
    private val auditLogService: AuditLogService
) {

    @GetMapping("/rules")
    @Operation(summary = "List automation rules for the authenticated household")
    fun listRules(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestParam(required = false) metricType: String?
    ): ResponseEntity<List<AutomationRuleResponse>> =
        ResponseEntity.ok(service.listRules(user.householdId, metricType))

    @PostMapping("/rules")
    @Operation(summary = "Create a new threshold automation rule")
    fun createRule(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @Valid @RequestBody request: CreateAutomationRuleRequest
    ): ResponseEntity<AutomationRuleResponse> {
        val created = service.createRule(user.householdId, request)
        auditLogService.record(
            householdId = user.householdId,
            actorId = user.email,
            actorRole = user.role.name,
            action = "CREATE",
            resourceType = "AUTOMATION_RULE",
            resourceId = created.id.toString()
        )
        return ResponseEntity.status(HttpStatus.CREATED).body(created)
    }

    @DeleteMapping("/rules/{id}")
    @Operation(summary = "Delete an automation rule")
    fun deleteRule(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable id: UUID
    ): ResponseEntity<Void> {
        service.deleteRule(user.householdId, id)
        auditLogService.record(
            householdId = user.householdId,
            actorId = user.email,
            actorRole = user.role.name,
            action = "DELETE",
            resourceType = "AUTOMATION_RULE",
            resourceId = id.toString()
        )
        return ResponseEntity.noContent().build()
    }

    @PostMapping("/evaluate")
    @Operation(summary = "Dry-run evaluate household rules against a simulated metric reading")
    fun evaluate(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @Valid @RequestBody request: EvaluateRuleRequest
    ): ResponseEntity<List<TriggeredAction>> =
        ResponseEntity.ok(service.evaluate(user.householdId, request))
}
