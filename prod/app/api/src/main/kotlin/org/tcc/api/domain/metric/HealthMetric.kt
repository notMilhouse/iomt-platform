package org.tcc.api.domain.metric

import java.time.Instant
import java.util.UUID

data class HealthMetric(
    val id: UUID,
    val profileId: UUID,
    val clusterId: UUID?,
    val sourceDeviceId: String?,
    val metricType: String,
    val metricValue: Double,
    val unit: String,
    val matchModality: String?,
    val matchConfidence: Float?,
    val metadataJson: String = "{}",
    val measuredAt: Instant,
    val recordedAt: Instant
) {
    init {
        require(metricType.isNotBlank() && metricType.length <= 48) {
            "Metric type must be 1..48 characters."
        }
        require(metricValue.isFinite()) { "Metric value must be finite." }
        require(unit.isNotBlank() && unit.length <= 24) {
            "Metric unit must be 1..24 characters."
        }
    }

    companion object {
        const val TYPE_WEIGHT_KG = "WEIGHT_KG"
        const val UNIT_KG = "kg"

        fun create(
            profileId: UUID,
            clusterId: UUID? = null,
            sourceDeviceId: String? = null,
            metricType: String,
            metricValue: Double,
            unit: String,
            matchModality: String? = null,
            matchConfidence: Float? = null,
            metadataJson: String = "{}",
            measuredAt: Instant,
            recordedAt: Instant = Instant.now()
        ): HealthMetric = HealthMetric(
            id = UUID.randomUUID(),
            profileId = profileId,
            clusterId = clusterId,
            sourceDeviceId = sourceDeviceId?.trim()?.takeIf { it.isNotEmpty() },
            metricType = metricType.trim().uppercase(),
            metricValue = metricValue,
            unit = unit.trim(),
            matchModality = matchModality?.trim()?.takeIf { it.isNotEmpty() },
            matchConfidence = matchConfidence,
            metadataJson = metadataJson.ifBlank { "{}" },
            measuredAt = measuredAt,
            recordedAt = recordedAt
        )
    }
}

interface HealthMetricRepository {
    fun save(metric: HealthMetric): HealthMetric
    fun saveAll(metrics: List<HealthMetric>): List<HealthMetric>
    fun findById(id: UUID): HealthMetric?
    fun findByProfileId(
        profileId: UUID,
        metricType: String? = null,
        from: Instant? = null,
        to: Instant? = null
    ): List<HealthMetric>
    fun findByClusterIds(
        clusterIds: Collection<UUID>,
        metricType: String? = null,
        from: Instant? = null,
        to: Instant? = null
    ): List<HealthMetric>
    fun deleteById(id: UUID)
}
