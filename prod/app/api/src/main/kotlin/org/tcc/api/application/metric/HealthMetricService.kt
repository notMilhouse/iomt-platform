package org.tcc.api.application.metric

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.tcc.api.application.metric.dto.CreateHealthMetricRequest
import org.tcc.api.application.metric.dto.HealthMetricResponse
import org.tcc.api.application.metric.dto.MetricAggregateSummary
import org.tcc.api.application.metric.dto.SubtreeMetricSummaryResponse
import org.tcc.api.domain.device.ClusterRepository
import org.tcc.api.domain.exception.ResourceNotFoundException
import org.tcc.api.domain.measurement.Measurement
import org.tcc.api.domain.metric.HealthMetric
import org.tcc.api.domain.metric.HealthMetricRepository
import org.tcc.api.domain.profile.ProfileRepository
import java.time.Instant
import java.util.UUID

@Service
class HealthMetricService(
    private val healthMetricRepository: HealthMetricRepository,
    private val profileRepository: ProfileRepository,
    private val clusterRepository: ClusterRepository
) {

    @Transactional
    fun createMetric(householdId: UUID, request: CreateHealthMetricRequest): HealthMetricResponse {
        if (!profileRepository.existsByIdAndHouseholdId(request.profileId, householdId)) {
            throw ResourceNotFoundException("Profile not found with id: ${request.profileId}")
        }

        val now = Instant.now()
        val metric = HealthMetric.create(
            profileId = request.profileId,
            clusterId = request.clusterId,
            sourceDeviceId = request.sourceDeviceId ?: Measurement.MANUAL_SOURCE_DEVICE_ID,
            metricType = request.metricType,
            metricValue = request.value,
            unit = request.unit,
            matchModality = null,
            matchConfidence = null,
            metadataJson = request.resolvedMetadataJson(),
            measuredAt = request.measuredAt ?: now,
            recordedAt = now
        )

        val saved = healthMetricRepository.save(metric)
        return HealthMetricResponse.from(saved)
    }

    @Transactional(readOnly = true)
    fun listByProfile(
        householdId: UUID,
        profileId: UUID,
        metricType: String? = null,
        from: Instant? = null,
        to: Instant? = null
    ): List<HealthMetricResponse> {
        if (!profileRepository.existsByIdAndHouseholdId(profileId, householdId)) {
            throw ResourceNotFoundException("Profile not found with id: $profileId")
        }
        return healthMetricRepository.findByProfileId(profileId, metricType, from, to)
            .map(HealthMetricResponse::from)
    }

    @Transactional
    fun deleteMetric(householdId: UUID, id: UUID) {
        val metric = healthMetricRepository.findById(id)
            ?: throw ResourceNotFoundException("Health metric not found with id: $id")
        if (!profileRepository.existsByIdAndHouseholdId(metric.profileId, householdId)) {
            throw ResourceNotFoundException("Health metric not found with id: $id")
        }
        healthMetricRepository.deleteById(id)
    }

    @Transactional
    fun recordWeightMetricForMeasurement(
        measurement: Measurement,
        clusterId: UUID? = null,
        matchModality: String? = null
    ): HealthMetric {
        val confidence = measurement.matchDistance?.let { (1.0f - it).coerceIn(0.0f, 1.0f) }
        val metric = HealthMetric.create(
            profileId = measurement.profileId,
            clusterId = clusterId,
            sourceDeviceId = measurement.sourceDeviceId,
            metricType = HealthMetric.TYPE_WEIGHT_KG,
            metricValue = measurement.weightKg.toDouble(),
            unit = HealthMetric.UNIT_KG,
            matchModality = matchModality,
            matchConfidence = confidence,
            measuredAt = measurement.measuredAt,
            recordedAt = measurement.recordedAt
        )
        return healthMetricRepository.save(metric)
    }

    @Transactional(readOnly = true)
    fun listByClusterSubtree(
        householdId: UUID,
        clusterSlug: String,
        metricType: String? = null,
        from: Instant? = null,
        to: Instant? = null,
        limit: Int = 500
    ): List<HealthMetricResponse> {
        val normalizedSlug = clusterSlug.trim().lowercase()
        val root = clusterRepository.findBySlug(normalizedSlug)
            ?.takeIf { it.householdId == householdId }
            ?: throw ResourceNotFoundException("Cluster not found with slug: $normalizedSlug")
        val subtreeIds = clusterRepository.findByHouseholdIdAndPathPrefix(householdId, root.path).map { it.id }
        val boundedLimit = limit.coerceIn(1, 5000)
        return healthMetricRepository.findByClusterIds(subtreeIds, metricType, from, to)
            .take(boundedLimit)
            .map(HealthMetricResponse::from)
    }

    @Transactional(readOnly = true)
    fun summarizeByClusterSubtree(
        householdId: UUID,
        clusterSlug: String,
        from: Instant? = null,
        to: Instant? = null
    ): SubtreeMetricSummaryResponse {
        val normalizedSlug = clusterSlug.trim().lowercase()
        val root = clusterRepository.findBySlug(normalizedSlug)
            ?.takeIf { it.householdId == householdId }
            ?: throw ResourceNotFoundException("Cluster not found with slug: $normalizedSlug")
        val subtreeClusters = clusterRepository.findByHouseholdIdAndPathPrefix(householdId, root.path)
        val readings = healthMetricRepository.findByClusterIds(subtreeClusters.map { it.id }, null, from, to)

        val aggregates = readings
            .groupBy { it.metricType to it.unit }
            .map { (key, group) ->
                val values = group.map { it.metricValue }
                MetricAggregateSummary(
                    metricType = key.first,
                    unit = key.second,
                    count = group.size.toLong(),
                    avg = values.average(),
                    min = values.minOrNull() ?: 0.0,
                    max = values.maxOrNull() ?: 0.0,
                    latestAt = group.maxOf { it.measuredAt }
                )
            }
            .sortedBy { it.metricType }

        return SubtreeMetricSummaryResponse(
            clusterSlug = root.slug,
            path = root.path,
            descendantClusterCount = subtreeClusters.size,
            totalReadings = readings.size.toLong(),
            metrics = aggregates
        )
    }
}
