package org.tcc.api.infrastructure.persistence.adapter

import jakarta.persistence.criteria.Predicate
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.domain.Specification
import org.springframework.stereotype.Component
import org.tcc.api.domain.metric.HealthMetric
import org.tcc.api.domain.metric.HealthMetricRepository
import org.tcc.api.domain.unassigned.UnassignedMeasurement
import org.tcc.api.domain.unassigned.UnassignedMeasurementRepository
import org.tcc.api.infrastructure.persistence.entity.HealthMetricJPAEntity
import org.tcc.api.infrastructure.persistence.entity.UnassignedMeasurementJPAEntity
import org.tcc.api.infrastructure.persistence.jpa.SpringDataHealthMetricRepository
import org.tcc.api.infrastructure.persistence.jpa.SpringDataUnassignedMeasurementRepository
import java.time.Instant
import java.util.UUID

@Component
class JPAUnassignedMeasurementRepository(
    private val springDataRepository: SpringDataUnassignedMeasurementRepository
) : UnassignedMeasurementRepository {
    override fun save(measurement: UnassignedMeasurement): UnassignedMeasurement =
        springDataRepository.save(UnassignedMeasurementJPAEntity.fromDomain(measurement)).toDomain()

    override fun findByIdAndHouseholdId(id: UUID, householdId: UUID): UnassignedMeasurement? =
        springDataRepository.findByIdAndHouseholdId(id, householdId)?.toDomain()

    override fun findAllByHouseholdId(householdId: UUID): List<UnassignedMeasurement> =
        springDataRepository.findAllByHouseholdIdOrderByMeasuredAtDesc(householdId).map { it.toDomain() }

    override fun deleteById(id: UUID) {
        springDataRepository.deleteById(id)
    }

    override fun deleteExpired(now: Instant): Long =
        springDataRepository.deleteExpired(now).toLong()
}

@Component
@ConditionalOnProperty(name = ["app.storage.timeseries"], havingValue = "postgres", matchIfMissing = true)
class JPAHealthMetricRepository(
    private val springDataRepository: SpringDataHealthMetricRepository
) : HealthMetricRepository {
    override fun save(metric: HealthMetric): HealthMetric =
        springDataRepository.save(HealthMetricJPAEntity.fromDomain(metric)).toDomain()

    override fun saveAll(metrics: List<HealthMetric>): List<HealthMetric> =
        springDataRepository.saveAll(metrics.map(HealthMetricJPAEntity::fromDomain)).map { it.toDomain() }

    override fun findById(id: UUID): HealthMetric? =
        springDataRepository.findById(id).map { it.toDomain() }.orElse(null)

    override fun findByProfileId(
        profileId: UUID,
        metricType: String?,
        from: Instant?,
        to: Instant?
    ): List<HealthMetric> {
        val spec = Specification<HealthMetricJPAEntity> { root, _, cb ->
            val predicates = mutableListOf<Predicate>()
            predicates += cb.equal(root.get<UUID>("profileId"), profileId)
            if (!metricType.isNullOrBlank()) {
                predicates += cb.equal(root.get<String>("metricType"), metricType.trim().uppercase())
            }
            if (from != null) {
                predicates += cb.greaterThanOrEqualTo(root.get("measuredAt"), from)
            }
            if (to != null) {
                predicates += cb.lessThanOrEqualTo(root.get("measuredAt"), to)
            }
            cb.and(*predicates.toTypedArray())
        }
        val sort = Sort.by(Sort.Direction.DESC, "measuredAt")
        return springDataRepository.findAll(spec, sort).map { it.toDomain() }
    }

    override fun findByClusterIds(
        clusterIds: Collection<UUID>,
        metricType: String?,
        from: Instant?,
        to: Instant?
    ): List<HealthMetric> {
        if (clusterIds.isEmpty()) return emptyList()
        val spec = Specification<HealthMetricJPAEntity> { root, _, cb ->
            val predicates = mutableListOf<Predicate>()
            predicates += root.get<UUID>("clusterId").`in`(clusterIds)
            if (!metricType.isNullOrBlank()) {
                predicates += cb.equal(root.get<String>("metricType"), metricType.trim().uppercase())
            }
            if (from != null) {
                predicates += cb.greaterThanOrEqualTo(root.get("measuredAt"), from)
            }
            if (to != null) {
                predicates += cb.lessThanOrEqualTo(root.get("measuredAt"), to)
            }
            cb.and(*predicates.toTypedArray())
        }
        val sort = Sort.by(Sort.Direction.DESC, "measuredAt")
        return springDataRepository.findAll(spec, sort).map { it.toDomain() }
    }

    override fun deleteById(id: UUID) {
        springDataRepository.deleteById(id)
    }
}
