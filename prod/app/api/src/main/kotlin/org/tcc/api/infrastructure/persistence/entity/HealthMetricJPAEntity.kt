package org.tcc.api.infrastructure.persistence.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.tcc.api.domain.metric.HealthMetric
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "health_metric")
class HealthMetricJPAEntity(
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    val id: UUID,

    @Column(name = "profile_id", nullable = false)
    val profileId: UUID,

    @Column(name = "cluster_id")
    val clusterId: UUID?,

    @Column(name = "source_device_id", length = 64)
    val sourceDeviceId: String?,

    @Column(name = "metric_type", nullable = false, length = 48)
    val metricType: String,

    @Column(name = "metric_value", nullable = false)
    val metricValue: Double,

    @Column(name = "unit", nullable = false, length = 24)
    val unit: String,

    @Column(name = "match_modality", length = 32)
    val matchModality: String?,

    @Column(name = "match_confidence")
    val matchConfidence: Float?,

    @Column(name = "metadata_json", nullable = false, columnDefinition = "text")
    val metadataJson: String,

    @Column(name = "measured_at", nullable = false)
    val measuredAt: Instant,

    @Column(name = "recorded_at", nullable = false, updatable = false)
    val recordedAt: Instant
) {
    fun toDomain(): HealthMetric = HealthMetric(
        id = id,
        profileId = profileId,
        clusterId = clusterId,
        sourceDeviceId = sourceDeviceId,
        metricType = metricType,
        metricValue = metricValue,
        unit = unit,
        matchModality = matchModality,
        matchConfidence = matchConfidence,
        metadataJson = metadataJson,
        measuredAt = measuredAt,
        recordedAt = recordedAt
    )

    companion object {
        fun fromDomain(metric: HealthMetric): HealthMetricJPAEntity = HealthMetricJPAEntity(
            id = metric.id,
            profileId = metric.profileId,
            clusterId = metric.clusterId,
            sourceDeviceId = metric.sourceDeviceId,
            metricType = metric.metricType,
            metricValue = metric.metricValue,
            unit = metric.unit,
            matchModality = metric.matchModality,
            matchConfidence = metric.matchConfidence,
            metadataJson = metric.metadataJson,
            measuredAt = metric.measuredAt,
            recordedAt = metric.recordedAt
        )
    }
}
