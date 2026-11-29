package org.tcc.api.infrastructure.api

import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import org.slf4j.LoggerFactory
import org.springframework.http.MediaType
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter
import org.tcc.api.domain.event.DeviceStatusEvent
import org.tcc.api.domain.event.IomtTelemetryRecordedEvent
import org.tcc.api.domain.event.LiveEventPublisherPort
import org.tcc.api.domain.event.MeasurementFailedEvent
import org.tcc.api.domain.event.MeasurementRecordedEvent
import org.tcc.api.domain.event.UnassignedMeasurementEvent
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

@Component
class SseBroadcaster(
    meterRegistry: MeterRegistry
) : LiveEventPublisherPort {

    private data class Subscriber(
        val emitter: SseEmitter,
        val householdId: UUID?
    )

    private val logger = LoggerFactory.getLogger(javaClass)
    private val subscribers = CopyOnWriteArrayList<Subscriber>()

    init {
        Gauge.builder("smartscale_active_sse_subscribers") { subscribers.size.toDouble() }
            .description("Number of active Server-Sent Events dashboard subscribers")
            .register(meterRegistry)
    }

    fun register(householdId: UUID? = null): SseEmitter {
        val emitter = SseEmitter(0L)
        val subscriber = Subscriber(emitter, householdId)
        subscribers.add(subscriber)

        emitter.onCompletion { subscribers.remove(subscriber) }
        emitter.onTimeout {
            subscribers.remove(subscriber)
            emitter.complete()
        }
        emitter.onError { subscribers.remove(subscriber) }

        try {
            emitter.send(SseEmitter.event().comment("connected"))
        } catch (ex: Exception) {
            subscribers.remove(subscriber)
        }

        return emitter
    }

    override fun publishMeasurementRecorded(event: MeasurementRecordedEvent) {
        broadcast("measurement.recorded", event, event.householdId)
    }

    override fun publishMeasurementFailed(event: MeasurementFailedEvent) {
        broadcast("measurement.failed", event, event.householdId)
    }

    override fun publishMeasurementUnassigned(event: UnassignedMeasurementEvent) {
        broadcast("measurement.unassigned", event, event.householdId)
    }

    override fun publishDeviceStatus(event: DeviceStatusEvent) {
        broadcast("device.status", event, event.householdId)
    }

    override fun publishIomtTelemetryRecorded(event: IomtTelemetryRecordedEvent) {
        broadcast("metric.recorded", event, event.householdId)
    }

    @Scheduled(fixedRate = HEARTBEAT_INTERVAL_MS)
    fun sendHeartbeat() {
        if (subscribers.isEmpty()) return
        val dead = mutableListOf<Subscriber>()
        for (subscriber in subscribers) {
            try {
                subscriber.emitter.send(SseEmitter.event().comment("heartbeat"))
            } catch (ex: IOException) {
                dead.add(subscriber)
            } catch (ex: IllegalStateException) {
                dead.add(subscriber)
            }
        }
        if (dead.isNotEmpty()) {
            subscribers.removeAll(dead.toSet())
        }
    }

    fun activeSubscriberCount(): Int = subscribers.size

    private fun broadcast(eventName: String, payload: Any, targetHouseholdId: UUID?) {
        if (subscribers.isEmpty()) return
        val dead = mutableListOf<Subscriber>()
        for (subscriber in subscribers) {
            if (targetHouseholdId != null && subscriber.householdId != null && subscriber.householdId != targetHouseholdId) {
                continue
            }
            try {
                subscriber.emitter.send(
                    SseEmitter.event()
                        .name(eventName)
                        .data(payload, MediaType.APPLICATION_JSON)
                )
            } catch (ex: Exception) {
                logger.debug("Removing disconnected SSE subscriber during {} broadcast: {}", eventName, ex.message)
                dead.add(subscriber)
            }
        }
        if (dead.isNotEmpty()) {
            subscribers.removeAll(dead.toSet())
        }
    }

    companion object {
        const val HEARTBEAT_INTERVAL_MS = 30_000L
    }
}
