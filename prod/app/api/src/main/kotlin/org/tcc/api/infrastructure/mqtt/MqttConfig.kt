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
import java.io.FileInputStream
import java.security.KeyStore
import java.util.UUID
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory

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
            if (mqttProperties.brokerUrl.startsWith("ssl://", ignoreCase = true) &&
                mqttProperties.truststorePath.isNotBlank()
            ) {
                socketFactory = buildTrustStoreSocketFactory(
                    mqttProperties.truststorePath,
                    mqttProperties.truststorePassword
                )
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
        val topics = arrayOf(
            mqttProperties.inboundTopic,
            mqttProperties.statusTopic,
            mqttProperties.iomtTelemetryTopic,
            mqttProperties.iomtStatusTopic
        )
        return MqttPahoMessageDrivenChannelAdapter(
            clientId,
            mqttClientFactory,
            *topics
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

    private fun buildTrustStoreSocketFactory(path: String, password: String): SSLSocketFactory {
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType())
        FileInputStream(path).use { input ->
            keyStore.load(input, password.takeIf { it.isNotEmpty() }?.toCharArray())
        }
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(keyStore)
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, tmf.trustManagers, null)
        return sslContext.socketFactory
    }
}
