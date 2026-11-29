package org.tcc.api.infrastructure.api

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter
import org.tcc.api.domain.exception.UnauthorizedException
import org.tcc.api.infrastructure.security.SseTicketService

@RestController
@RequestMapping("/api/events")
@Tag(name = "Events", description = "Real-time Server-Sent Events stream for dashboard updates")
class SseEventController(
    private val sseBroadcaster: SseBroadcaster,
    private val sseTicketService: SseTicketService
) {

    @GetMapping("/stream", produces = [MediaType.TEXT_EVENT_STREAM_VALUE])
    @Operation(summary = "Subscribe to live household events using a single-use SSE ticket")
    fun streamEvents(
        @RequestParam(name = "ticket", required = false) ticket: String?
    ): SseEmitter {
        val entry = sseTicketService.consumeTicket(ticket)
            ?: throw UnauthorizedException("A valid single-use SSE ticket is required.")
        return sseBroadcaster.register(entry.householdId)
    }
}
