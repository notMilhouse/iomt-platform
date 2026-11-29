package org.tcc.api.infrastructure.api

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter

@RestController
@RequestMapping("/api/events")
@Tag(name = "Events", description = "Real-time Server-Sent Events stream for dashboard updates")
class SseEventController(
    private val sseBroadcaster: SseBroadcaster
) {

    @GetMapping("/stream", produces = [MediaType.TEXT_EVENT_STREAM_VALUE])
    @Operation(summary = "Subscribe to live weigh-in events (measurement.recorded, measurement.failed)")
    fun streamEvents(): SseEmitter = sseBroadcaster.register()
}
