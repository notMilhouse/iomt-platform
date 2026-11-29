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
import org.tcc.api.application.device.DeviceService
import org.tcc.api.application.device.dto.DeviceStatusPayload
import org.tcc.api.application.weighin.WeighInOrchestrationService
import org.tcc.api.domain.event.IomtTelemetryFailedEvent
import org.tcc.api.domain.event.IomtTelemetryRecordedEvent
import org.tcc.api.domain.event.LiveEventPublisherPort
import org.tcc.api.domain.event.MeasurementFailedEvent
import org.tcc.api.domain.event.MeasurementRecordedEvent
import org.tcc.api.domain.event.WeighInFailureReason
import org.tcc.api.domain.event.WeighInOutcomePublisherPort
import org.tcc.api.infrastructure.config.MqttProperties
import org.tcc.api.infrastructure.mqtt.dto.DeviceStatusMessage
import org.tcc.api.infrastructure.mqtt.dto.FailedMeasurementMessage
import org.tcc.api.infrastructure.mqtt.dto.IomtFailedTelemetryMessage
import org.tcc.api.infrastructure.mqtt.dto.IomtProfiledTelemetryMessage
import org.tcc.api.infrastructure.mqtt.dto.IomtUnprofiledTelemetryMessage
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

    override fun publishIomtProfiled(event: IomtTelemetryRecordedEvent) {
        val topic = iomtProfiledTopic(event.clusterSlug, event.moduleId)
        val payload = objectMapper.writeValueAsString(IomtProfiledTelemetryMessage.from(event))
        send(topic, payload)
    }

    override fun publishIomtFailed(event: IomtTelemetryFailedEvent) {
        val topic = iomtFailedTopic(event.clusterSlug, event.moduleId)
        val payload = objectMapper.writeValueAsString(IomtFailedTelemetryMessage.from(event))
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

        fun iomtProfiledTopic(clusterSlug: String, moduleId: String): String =
            "iomt/v1/clusters/$clusterSlug/modules/$moduleId/telemetry/profiled"

        fun iomtFailedTopic(clusterSlug: String, moduleId: String): String =
            "iomt/v1/clusters/$clusterSlug/modules/$moduleId/telemetry/failed"
    }
}

@Component
@ConditionalOnProperty(prefix = "app.mqtt", name = ["enabled"], havingValue = "true")
class MqttWeighInInboundListener(
    private val objectMapper: ObjectMapper,
    private val weighInOrchestrationService: WeighInOrchestrationService,
    private val deviceService: DeviceService,
    private val outcomePublisher: WeighInOutcomePublisherPort,
    private val liveEventPublisher: LiveEventPublisherPort
) {

    private val logger = LoggerFactory.getLogger(javaClass)

    @ServiceActivator(inputChannel = "mqttInputChannel")
    fun onMessage(message: Message<String>) {
        val topic = message.headers[MqttHeaders.RECEIVED_TOPIC]?.toString() ?: ""
        val rawPayload = message.payload

        val legacyWeighInMatch = LEGACY_MEASUREMENT_PATTERN.matchEntire(topic)
        if (legacyWeighInMatch != null) {
            handleLegacyWeighIn(legacyWeighInMatch.groupValues[1], rawPayload)
            return
        }

        val legacyStatusMatch = LEGACY_STATUS_PATTERN.matchEntire(topic)
        if (legacyStatusMatch != null) {
            handleStatusMessage(deviceId = legacyStatusMatch.groupValues[1], clusterSlug = null, rawPayload = rawPayload)
            return
        }

        val iomtTelemetryMatch = IOMT_TELEMETRY_PATTERN.matchEntire(topic)
        if (iomtTelemetryMatch != null) {
            handleIomtTelemetry(
                clusterSlug = iomtTelemetryMatch.groupValues[1],
                moduleId = iomtTelemetryMatch.groupValues[2],
                rawPayload = rawPayload
            )
            return
        }

        val iomtStatusMatch = IOMT_STATUS_PATTERN.matchEntire(topic)
        if (iomtStatusMatch != null) {
            handleStatusMessage(
                deviceId = iomtStatusMatch.groupValues[2],
                clusterSlug = iomtStatusMatch.groupValues[1],
                rawPayload = rawPayload
            )
            return
        }

        logger.warn("Ignoring MQTT message on unrecognized topic={}", topic)
    }

    private fun handleLegacyWeighIn(topicDeviceId: String, rawPayload: String) {
        val parsed = try {
            objectMapper.readValue(rawPayload, UnprofiledMeasurementMessage::class.java)
        } catch (ex: Exception) {
            logger.warn("Failed to deserialize legacy weigh-in payload for device={}: {}", topicDeviceId, ex.message)
            val failed = MeasurementFailedEvent(
                correlationId = UUID.randomUUID().toString(),
                deviceId = topicDeviceId,
                reason = WeighInFailureReason.INVALID_PAYLOAD,
                message = "Malformed JSON payload received on unprofiled measurements topic.",
                bestDistance = null,
                retryAllowed = false,
                timestamp = Instant.now()
            )
            runCatching { outcomePublisher.publishFailed(failed) }
            runCatching { liveEventPublisher.publishMeasurementFailed(failed) }
            return
        }

        weighInOrchestrationService.handleUnprofiledWeighIn(parsed.toDomain())
    }

    private fun handleIomtTelemetry(clusterSlug: String, moduleId: String, rawPayload: String) {
        val parsed = try {
            objectMapper.readValue(rawPayload, IomtUnprofiledTelemetryMessage::class.java)
        } catch (ex: Exception) {
            logger.warn(
                "Failed to deserialize IoMT telemetry payload (cluster={}, module={}): {}",
                clusterSlug,
                moduleId,
                ex.message
            )
            val failed = IomtTelemetryFailedEvent(
                correlationId = UUID.randomUUID().toString(),
                clusterSlug = clusterSlug,
                moduleId = moduleId,
                reason = WeighInFailureReason.INVALID_PAYLOAD,
                message = "Malformed JSON payload received on IoMT telemetry topic.",
                bestDistance = null,
                retryAllowed = false,
                timestamp = Instant.now()
            )
            runCatching { outcomePublisher.publishIomtFailed(failed) }
            return
        }

        weighInOrchestrationService.handleIomtTelemetry(parsed.toDomain(clusterSlug, moduleId))
    }

    private fun handleStatusMessage(deviceId: String, clusterSlug: String?, rawPayload: String) {
        val trimmed = rawPayload.trim()
        if (trimmed.isEmpty()) return

        val payload = if (trimmed.startsWith("{")) {
            runCatching {
                objectMapper.readValue(trimmed, DeviceStatusMessage::class.java).toPayload()
            }.getOrElse { ex ->
                logger.warn("Failed to parse JSON status payload for device={}: {}", deviceId, ex.message)
                return
            }
        } else {
            DeviceStatusPayload(status = trimmed.lowercase())
        }

        runCatching {
            deviceService.handleDeviceStatus(deviceId = deviceId, clusterSlug = clusterSlug, payload = payload)
        }.onFailure { ex ->
            logger.error("Failed to process status message for device={}: {}", deviceId, ex.message, ex)
        }
    }

    companion object {
        private val LEGACY_MEASUREMENT_PATTERN = Regex("^smartscale/v1/devices/([^/]+)/measurements/unprofiled$")
        private val LEGACY_STATUS_PATTERN = Regex("^smartscale/v1/devices/([^/]+)/status$")
        private val IOMT_TELEMETRY_PATTERN = Regex("^iomt/v1/clusters/([^/]+)/modules/([^/]+)/telemetry/unprofiled$")
        private val IOMT_STATUS_PATTERN = Regex("^iomt/v1/clusters/([^/]+)/modules/([^/]+)/status$")

        fun extractDeviceIdFromTopic(topic: String): String? =
            LEGACY_MEASUREMENT_PATTERN.matchEntire(topic)?.groupValues?.getOrNull(1)
    }
}
