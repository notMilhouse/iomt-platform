package org.tcc.api.infrastructure.metrics

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Timer
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit

@Component
class HubMetrics(
    private val meterRegistry: MeterRegistry
) {

    fun recordWeighIn(outcome: String, deviceId: String, reason: String = "none") {
        Counter.builder("smartscale_weighin_total")
            .description("Total weigh-in and telemetry identification outcomes")
            .tag("outcome", outcome)
            .tag("device_id", deviceId.ifBlank { "unknown" })
            .tag("reason", reason)
            .register(meterRegistry)
            .increment()
    }

    fun recordWeighInLatency(measuredAt: Instant, recordedAt: Instant) {
        val duration = Duration.between(measuredAt, recordedAt)
        val nonNegativeNanos = duration.toNanos().coerceAtLeast(0L)
        Timer.builder("smartscale_weighin_latency_seconds")
            .description("End-to-end latency between edge measurement and hub recording")
            .register(meterRegistry)
            .record(nonNegativeNanos, TimeUnit.NANOSECONDS)
    }

    fun <T> timeVectorSearch(block: () -> T): T {
        val startNanos = System.nanoTime()
        return try {
            block()
        } finally {
            val elapsedNanos = (System.nanoTime() - startNanos).coerceAtLeast(0L)
            Timer.builder("smartscale_vector_search_duration_seconds")
                .description("Duration of pgvector HNSW biometric similarity queries")
                .register(meterRegistry)
                .record(elapsedNanos, TimeUnit.NANOSECONDS)
        }
    }

    fun recordInferenceExtract(status: String, durationNanos: Long) {
        Timer.builder("smartscale_inference_extract_duration_seconds")
            .description("Duration of facial embedding extraction calls to FaceInferenceService")
            .tag("status", status)
            .register(meterRegistry)
            .record(durationNanos.coerceAtLeast(0L), TimeUnit.NANOSECONDS)
    }
}
