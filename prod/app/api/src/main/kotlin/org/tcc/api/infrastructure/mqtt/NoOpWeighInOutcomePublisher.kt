package org.tcc.api.infrastructure.mqtt

import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import org.tcc.api.domain.event.IomtTelemetryFailedEvent
import org.tcc.api.domain.event.IomtTelemetryRecordedEvent
import org.tcc.api.domain.event.MeasurementFailedEvent
import org.tcc.api.domain.event.MeasurementRecordedEvent
import org.tcc.api.domain.event.WeighInOutcomePublisherPort

@Component
@ConditionalOnProperty(prefix = "app.mqtt", name = ["enabled"], havingValue = "false", matchIfMissing = true)
class NoOpWeighInOutcomePublisher : WeighInOutcomePublisherPort {

    private val logger = LoggerFactory.getLogger(javaClass)

    override fun publishProfiled(event: MeasurementRecordedEvent) {
        logger.debug("MQTT disabled; skipping profiled publish for correlationId={}", event.correlationId)
    }

    override fun publishFailed(event: MeasurementFailedEvent) {
        logger.debug("MQTT disabled; skipping failed publish for correlationId={}", event.correlationId)
    }

    override fun publishIomtProfiled(event: IomtTelemetryRecordedEvent) {
        logger.debug("MQTT disabled; skipping IoMT profiled publish for correlationId={}", event.correlationId)
    }

    override fun publishIomtFailed(event: IomtTelemetryFailedEvent) {
        logger.debug("MQTT disabled; skipping IoMT failed publish for correlationId={}", event.correlationId)
    }
}
