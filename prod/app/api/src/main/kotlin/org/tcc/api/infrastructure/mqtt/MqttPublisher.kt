package org.tcc.api.infrastructure.mqtt

import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.integration.mqtt.support.MqttHeaders
import org.springframework.integration.support.MessageBuilder
import org.springframework.messaging.MessageChannel
import org.springframework.stereotype.Component

interface MqttPublisher {
    fun publish(topic: String, payload: Any)
}

@Component
@ConditionalOnProperty(prefix = "app.mqtt", name = ["enabled"], havingValue = "true", matchIfMissing = true)
class SpringIntegrationMqttPublisher(
    @Qualifier("mqttOutboundChannel")
    private val mqttOutboundChannel: MessageChannel,
    private val objectMapper: ObjectMapper
) : MqttPublisher {

    override fun publish(topic: String, payload: Any) {
        val json = objectMapper.writeValueAsString(payload)
        val message = MessageBuilder
            .withPayload(json)
            .setHeader(MqttHeaders.TOPIC, topic)
            .setHeader(MqttHeaders.QOS, 1)
            .build()
        mqttOutboundChannel.send(message)
    }
}

@Component
@ConditionalOnMissingBean(MqttPublisher::class)
class NoOpMqttPublisher : MqttPublisher {
    private val logger = LoggerFactory.getLogger(javaClass)

    override fun publish(topic: String, payload: Any) {
        logger.debug("MQTT disabled; skipping publish to topic={}", topic)
    }
}
