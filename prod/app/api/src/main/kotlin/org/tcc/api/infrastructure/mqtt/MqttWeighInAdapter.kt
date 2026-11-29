package org.tcc.api.infrastructure.mqtt

import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.integration.annotation.ServiceActivator
import org.springframework.integration.mqtt.support.MqttHeaders
import org.springframework.messaging.Message
import org.springframework.messaging.MessageChannel
import org.springframework.messaging.support.MessageBuilder
import org.springframework.stereotype.Component
import org.tcc.api.application.weighin.WeighInOrchestrationService
import org.tcc.api.domain.event.LiveEventPublisherPort
import org.tcc.api.domain.event.MeasurementFailedEvent
import org.tcc.api.domain.event.MeasurementRecordedEvent
import org.tcc.api.domain.event.WeighInFailureReason
import org.tcc.api.domain.event.WeighInOutcomePublisherPort
import org.tcc.api.infrastructure.config.MqttProperties
import org.tcc.api.infrastructure.mqtt.dto.FailedMeasurementMessage
import org.tcc.api.infrastructure.mqtt.dto.ProfiledMeasurementMessage
import org.tcc.api.infrastructure.mqtt.dto.UnprofiledMeasurementMessage
import java.time.Instant
import java.util.UUID

@Component
@ConditionalOnProperty(prefix = "app.mqtt", name = ["enabled"], havingValue = "true")
class MqttWeighInOutcomePublisher(
    @Qualifier("mqttOutboundChannel")
    private val mqttOutboundChannel: MessageChannel,
    private val objectMapper: ObjectMapper,
    private val mqttProperties: MqttProperties
) : WeighInOutcomePublisherPort {

    private val logger = LoggerFactory.getLogger(javaClass)

    override fun publishProfiled(event: MeasurementRecordedEvent) {
        val topic = profiledTopic(event.deviceId)
        val payload = objectMapper.writeValueAsString(ProfiledMeasurementMessage.from(event))
        send(topic, payload)
    }

    override fun publishFailed(event: MeasurementFailedEvent) {
        val topic = failedTopic(event.deviceId)
        val payload = objectMapper.writeValueAsString(FailedMeasurementMessage.from(event))
        send(topic, payload)
    }

    private fun send(topic: String, payload: String) {
        val message = MessageBuilder.withPayload(payload)
            .setHeader(MqttHeaders.TOPIC, topic)
            .setHeader(MqttHeaders.QOS, mqttProperties.qos)
            .setHeader(MqttHeaders.RETAINED, false)
            .build()
        logger.debug("Publishing MQTT message to topic={}", topic)
        mqttOutboundChannel.send(message)
    }

    companion object {
        fun profiledTopic(deviceId: String): String =
            "smartscale/v1/devices/$deviceId/measurements/profiled"

        fun failedTopic(deviceId: String): String =
            "smartscale/v1/devices/$deviceId/measurements/failed"
    }
}

@Component
@ConditionalOnProperty(prefix = "app.mqtt", name = ["enabled"], havingValue = "true")
class MqttWeighInInboundListener(
    private val objectMapper: ObjectMapper,
    private val weighInOrchestrationService: WeighInOrchestrationService,
    private val outcomePublisher: WeighInOutcomePublisherPort,
    private val liveEventPublisher: LiveEventPublisherPort
) {

    private val logger = LoggerFactory.getLogger(javaClass)

    @ServiceActivator(inputChannel = "mqttInputChannel")
    fun onMessage(message: Message<String>) {
        val topic = message.headers[MqttHeaders.RECEIVED_TOPIC]?.toString() ?: ""
        val rawPayload = message.payload

        val parsed = try {
            objectMapper.readValue(rawPayload, UnprofiledMeasurementMessage::class.java)
        } catch (ex: Exception) {
            logger.warn("Failed to deserialize MQTT payload from topic={}: {}", topic, ex.message)
            val fallbackDeviceId = extractDeviceIdFromTopic(topic)
            if (fallbackDeviceId != null) {
                val failed = MeasurementFailedEvent(
                    correlationId = UUID.randomUUID().toString(),
                    deviceId = fallbackDeviceId,
                    reason = WeighInFailureReason.INVALID_PAYLOAD,
                    message = "Malformed JSON payload received on unprofiled measurements topic.",
                    bestDistance = null,
                    retryAllowed = false,
                    timestamp = Instant.now()
                )
                runCatching { outcomePublisher.publishFailed(failed) }
                runCatching { liveEventPublisher.publishMeasurementFailed(failed) }
            }
            return
        }

        weighInOrchestrationService.handleUnprofiledWeighIn(parsed.toDomain())
    }

    companion object {
        private val TOPIC_PATTERN = Regex("^smartscale/v1/devices/([^/]+)/measurements/unprofiled$")

        fun extractDeviceIdFromTopic(topic: String): String? =
            TOPIC_PATTERN.matchEntire(topic)?.groupValues?.getOrNull(1)
    }
}
