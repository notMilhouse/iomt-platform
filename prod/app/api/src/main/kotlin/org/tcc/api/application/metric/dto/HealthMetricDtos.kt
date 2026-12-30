package org.tcc.api.application.metric.dto

import com.fasterxml.jackson.annotation.JsonAlias
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import org.tcc.api.domain.metric.HealthMetric
import java.time.Instant
import java.util.UUID

private val metricDtoObjectMapper = ObjectMapper()
private val mapTypeRef = object : TypeReference<Map<String, Any?>>() {}

data class CreateHealthMetricRequest(
    @field:NotNull(message = "Profile ID is required.")
    val profileId: UUID,

    @field:NotBlank(message = "Metric type is required.")
    @field:Size(max = 48, message = "Metric type must not exceed 48 characters.")
    val metricType: String,

    @field:NotNull(message = "Metric value is required.")
    @JsonAlias("metricValue")
    val value: Double,

    @field:NotBlank(message = "Unit is required.")
    @field:Size(max = 24, message = "Unit must not exceed 24 characters.")
    val unit: String,

    @field:Size(max = 64, message = "Source device ID must not exceed 64 characters.")
    val sourceDeviceId: String? = null,

    val clusterId: UUID? = null,

    val metadata: Map<String, Any?>? = null,

    val metadataJson: String? = null,

    val measuredAt: Instant? = null
) {
    fun resolvedMetadataJson(): String = when {
        metadata != null -> metricDtoObjectMapper.writeValueAsString(metadata)
        !metadataJson.isNullOrBlank() -> metadataJson
        else -> "{}"
    }
}

data class HealthMetricResponse(
    val id: UUID,
    val profileId: UUID,
    val clusterId: UUID?,
    val sourceDeviceId: String?,
    val metricType: String,
    val value: Double,
    val unit: String,
    val matchModality: String?,
    val matchConfidence: Float?,
    val metadata: Map<String, Any?>,
    val measuredAt: Instant,
    val recordedAt: Instant
) {
    companion object {
        fun from(metric: HealthMetric): HealthMetricResponse = HealthMetricResponse(
            id = metric.id,
            profileId = metric.profileId,
            clusterId = metric.clusterId,
            sourceDeviceId = metric.sourceDeviceId,
            metricType = metric.metricType,
            value = metric.metricValue,
            unit = metric.unit,
            matchModality = metric.matchModality,
            matchConfidence = metric.matchConfidence,
            metadata = parseJsonObject(metric.metadataJson),
            measuredAt = metric.measuredAt,
            recordedAt = metric.recordedAt
        )

        private fun parseJsonObject(raw: String): Map<String, Any?> = try {
            if (raw.isBlank()) emptyMap() else metricDtoObjectMapper.readValue(raw, mapTypeRef)
        } catch (_: Exception) {
            emptyMap()
        }
    }
}

data class MetricAggregateSummary(
    val metricType: String,
    val unit: String,
    val count: Long,
    val avg: Double,
    val min: Double,
    val max: Double,
    val latestAt: Instant
)

data class SubtreeMetricSummaryResponse(
    val clusterSlug: String,
    val path: String,
    val descendantClusterCount: Int,
    val totalReadings: Long,
    val metrics: List<MetricAggregateSummary>
)
