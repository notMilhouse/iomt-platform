package org.tcc.api.infrastructure.api

import org.slf4j.LoggerFactory
import org.springframework.http.MediaType
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter
import org.tcc.api.domain.event.LiveEventPublisherPort
import org.tcc.api.domain.event.MeasurementFailedEvent
import org.tcc.api.domain.event.MeasurementRecordedEvent
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

@Component
class SseBroadcaster : LiveEventPublisherPort {

    private val logger = LoggerFactory.getLogger(javaClass)
    private val emitters = CopyOnWriteArrayList<SseEmitter>()

    fun register(): SseEmitter {
        val emitter = SseEmitter(0L)
        emitters.add(emitter)

        emitter.onCompletion { emitters.remove(emitter) }
        emitter.onTimeout {
            emitters.remove(emitter)
            emitter.complete()
        }
        emitter.onError { emitters.remove(emitter) }

        try {
            emitter.send(SseEmitter.event().comment("connected"))
        } catch (ex: Exception) {
            emitters.remove(emitter)
        }

        return emitter
    }

    override fun publishMeasurementRecorded(event: MeasurementRecordedEvent) {
        broadcast("measurement.recorded", event)
    }

    override fun publishMeasurementFailed(event: MeasurementFailedEvent) {
        broadcast("measurement.failed", event)
    }

    @Scheduled(fixedRate = HEARTBEAT_INTERVAL_MS)
    fun sendHeartbeat() {
        if (emitters.isEmpty()) return
        val deadEmitters = mutableListOf<SseEmitter>()
        for (emitter in emitters) {
            try {
                emitter.send(SseEmitter.event().comment("heartbeat"))
            } catch (ex: IOException) {
                deadEmitters.add(emitter)
            } catch (ex: IllegalStateException) {
                deadEmitters.add(emitter)
            }
        }
        if (deadEmitters.isNotEmpty()) {
            emitters.removeAll(deadEmitters.toSet())
        }
    }

    fun activeSubscriberCount(): Int = emitters.size

    private fun broadcast(eventName: String, payload: Any) {
        if (emitters.isEmpty()) return
        val deadEmitters = mutableListOf<SseEmitter>()
        for (emitter in emitters) {
            try {
                emitter.send(
                    SseEmitter.event()
                        .name(eventName)
                        .data(payload, MediaType.APPLICATION_JSON)
                )
            } catch (ex: Exception) {
                logger.debug("Removing disconnected SSE subscriber during {} broadcast: {}", eventName, ex.message)
                deadEmitters.add(emitter)
            }
        }
        if (deadEmitters.isNotEmpty()) {
            emitters.removeAll(deadEmitters.toSet())
        }
    }

    companion object {
        const val HEARTBEAT_INTERVAL_MS = 30_000L
    }
}
