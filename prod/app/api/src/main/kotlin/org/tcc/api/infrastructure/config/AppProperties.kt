package org.tcc.api.infrastructure.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "app.cors")
data class CorsProperties(
    val allowedOrigins: List<String> = listOf(
        "http://localhost:3000",
        "http://localhost:5173",
        "http://127.0.0.1:3000",
        "http://127.0.0.1:5173"
    )
)

@ConfigurationProperties(prefix = "app.inference")
data class InferenceProperties(
    val baseUrl: String = "http://localhost:8000",
    val connectTimeoutMs: Long = 3000,
    val readTimeoutMs: Long = 15000
)

@ConfigurationProperties(prefix = "app.biometrics")
data class BiometricsProperties(
    val maxCosineDistance: Double = 0.45,
    val activeModelVersion: String = "buffalo_s:w600k_mbf:v1",
    val embeddingDimension: Int = 512
)

@ConfigurationProperties(prefix = "app.mqtt")
data class MqttProperties(
    val enabled: Boolean = true,
    val brokerUrl: String = "tcp://localhost:1883",
    val username: String = "hub-service",
    val password: String = "hub-service-pass",
    val clientIdPrefix: String = "hub-service",
    val qos: Int = 1,
    val inboundTopic: String = "smartscale/v1/devices/+/measurements/unprofiled"
)
