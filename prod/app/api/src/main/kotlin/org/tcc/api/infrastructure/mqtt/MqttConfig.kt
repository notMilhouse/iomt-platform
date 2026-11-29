package org.tcc.api.infrastructure.mqtt

import org.eclipse.paho.client.mqttv3.MqttConnectOptions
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
import org.tcc.api.infrastructure.config.MqttProperties
import java.util.UUID

@Configuration
@ConditionalOnProperty(prefix = "app.mqtt", name = ["enabled"], havingValue = "true")
class MqttConfig(
    private val mqttProperties: MqttProperties
) {

    @Bean
    fun mqttClientFactory(): MqttPahoClientFactory {
        val options = MqttConnectOptions().apply {
            serverURIs = arrayOf(mqttProperties.brokerUrl)
            if (mqttProperties.username.isNotBlank()) {
                userName = mqttProperties.username
                password = mqttProperties.password.toCharArray()
            }
            isAutomaticReconnect = true
            isCleanSession = true
            connectionTimeout = 10
            keepAliveInterval = 30
        }
        return DefaultMqttPahoClientFactory().apply {
            connectionOptions = options
        }
    }

    @Bean("mqttInputChannel")
    fun mqttInputChannel(): MessageChannel = DirectChannel()

    @Bean("mqttOutboundChannel")
    fun mqttOutboundChannel(): MessageChannel = DirectChannel()

    @Bean
    fun mqttInboundAdapter(
        mqttClientFactory: MqttPahoClientFactory,
        mqttInputChannel: MessageChannel
    ): MessageProducer {
        val clientId = "${mqttProperties.clientIdPrefix}-in-${UUID.randomUUID().toString().take(8)}"
        return MqttPahoMessageDrivenChannelAdapter(
            clientId,
            mqttClientFactory,
            mqttProperties.inboundTopic
        ).apply {
            setCompletionTimeout(5_000)
            setConverter(DefaultPahoMessageConverter())
            setQos(mqttProperties.qos)
            outputChannel = mqttInputChannel
        }
    }

    @Bean
    @ServiceActivator(inputChannel = "mqttOutboundChannel")
    fun mqttOutboundHandler(mqttClientFactory: MqttPahoClientFactory): MessageHandler {
        val clientId = "${mqttProperties.clientIdPrefix}-out-${UUID.randomUUID().toString().take(8)}"
        return MqttPahoMessageHandler(clientId, mqttClientFactory).apply {
            setAsync(true)
            setDefaultQos(mqttProperties.qos)
            setDefaultRetained(false)
        }
    }
}
