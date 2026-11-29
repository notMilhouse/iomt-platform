package org.tcc.api.infrastructure.mqtt

import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.integration.annotation.ServiceActivator
import org.springframework.integration.channel.DirectChannel
import org.springframework.integration.core.MessageProducer
import org.springframework.integration.mqtt.core.DefaultMqttPahoClientFactory
import org.springframework.integration.mqtt.core.MqttPahoClientFactory
import org.springframework.integration.mqtt.inbound.MqttPahoMessageDrivenChannelAdapter
import org.springframework.integration.mqtt.outbound.MqttPahoMessageHandler
import org.springframework.integration.mqtt.support.DefaultPahoMessageConverter
import org.springframework.messaging.MessageChannel
import org.springframework.messaging.MessageHandler
import java.util.UUID

@Configuration
@ConditionalOnProperty(prefix = "app.mqtt", name = ["enabled"], havingValue = "true", matchIfMissing = true)
class MqttConfig(
    @Value("\${app.mqtt.broker-url:tcp://localhost:1883}")
    private val brokerUrl: String,
    @Value("\${app.mqtt.client-id:hub-service}")
    private val clientId: String
) {

    @Bean
    fun mqttPahoClientFactory(): MqttPahoClientFactory {
        val options = MqttConnectOptions().apply {
            serverURIs = arrayOf(brokerUrl)
            isAutomaticReconnect = true
            isCleanSession = true
            connectionTimeout = 10
            keepAliveInterval = 30
        }
        return DefaultMqttPahoClientFactory().apply {
            connectionOptions = options
        }
    }

    @Bean
    fun mqttInputChannel(): MessageChannel = DirectChannel()

    @Bean
    fun mqttOutboundChannel(): MessageChannel = DirectChannel()

    @Bean
    fun mqttInboundAdapter(
        mqttPahoClientFactory: MqttPahoClientFactory,
        mqttInputChannel: MessageChannel
    ): MessageProducer {
        val inboundClientId = "${clientId}-in-${UUID.randomUUID().toString().take(8)}"
        return MqttPahoMessageDrivenChannelAdapter(
            inboundClientId,
            mqttPahoClientFactory,
            MqttTopics.MEASUREMENT_TAKEN_UNPROFILED
        ).apply {
            setCompletionTimeout(5000)
            setConverter(DefaultPahoMessageConverter())
            setQos(1)
            outputChannel = mqttInputChannel
        }
    }

    @Bean
    @ServiceActivator(inputChannel = "mqttInputChannel")
    fun mqttInboundHandler(measurementMqttHandler: MeasurementMqttHandler): MessageHandler {
        return MessageHandler { message ->
            val payload = when (val raw = message.payload) {
                is String -> raw
                is ByteArray -> raw.decodeToString()
                else -> raw.toString()
            }
            measurementMqttHandler.handleRawMessage(payload)
        }
    }

    @Bean
    @ServiceActivator(inputChannel = "mqttOutboundChannel")
    fun mqttOutboundHandler(mqttPahoClientFactory: MqttPahoClientFactory): MessageHandler {
        val outboundClientId = "${clientId}-out-${UUID.randomUUID().toString().take(8)}"
        return MqttPahoMessageHandler(outboundClientId, mqttPahoClientFactory).apply {
            setAsync(true)
            setDefaultQos(1)
            setDefaultTopic(MqttTopics.MEASUREMENT_REGISTERED_PROFILED)
        }
    }
}
