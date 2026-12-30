package org.tcc.api.infrastructure.persistence.cassandra

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import org.tcc.api.domain.metric.HealthMetric
import org.tcc.api.domain.metric.HealthMetricRepository
import java.time.Instant
import java.util.UUID

/**
 * Infrastructure port for executing Cassandra/ScyllaDB CQL operations.
 * Keeps the opt-in adapter decoupled from a specific driver version and
 * allows straightforward unit testing without a live cluster.
 */
interface CassandraMetricStore {
    fun upsert(metric: HealthMetric)
    fun findById(id: UUID): HealthMetric?
    fun queryByProfile(
        profileId: UUID,
        metricType: String? = null,
        from: Instant? = null,
        to: Instant? = null
    ): List<HealthMetric>
    fun queryByClusters(
        clusterIds: Collection<UUID>,
        metricType: String? = null,
        from: Instant? = null,
        to: Instant? = null
    ): List<HealthMetric>
    fun deleteById(id: UUID)
}

/**
 * Opt-in high-throughput time-series adapter for Cassandra/ScyllaDB.
 * Enabled when `app.storage.timeseries=cassandra` (e.g. via the `cassandra` Spring profile).
 * Default deployments continue to use [org.tcc.api.infrastructure.persistence.adapter.JPAHealthMetricRepository].
 */
@Component
@ConditionalOnProperty(name = ["app.storage.timeseries"], havingValue = "cassandra")
class CassandraHealthMetricRepository(
    private val store: CassandraMetricStore
) : HealthMetricRepository {

    override fun save(metric: HealthMetric): HealthMetric {
        store.upsert(metric)
        return metric
    }

    override fun saveAll(metrics: List<HealthMetric>): List<HealthMetric> {
        metrics.forEach(store::upsert)
        return metrics
    }

    override fun findById(id: UUID): HealthMetric? = store.findById(id)

    override fun findByProfileId(
        profileId: UUID,
        metricType: String?,
        from: Instant?,
        to: Instant?
    ): List<HealthMetric> = store.queryByProfile(
        profileId = profileId,
        metricType = metricType?.trim()?.uppercase()?.takeIf { it.isNotEmpty() },
        from = from,
        to = to
    ).sortedByDescending { it.measuredAt }

    override fun findByClusterIds(
        clusterIds: Collection<UUID>,
        metricType: String?,
        from: Instant?,
        to: Instant?
    ): List<HealthMetric> {
        if (clusterIds.isEmpty()) return emptyList()
        return store.queryByClusters(
            clusterIds = clusterIds,
            metricType = metricType?.trim()?.uppercase()?.takeIf { it.isNotEmpty() },
            from = from,
            to = to
        ).sortedByDescending { it.measuredAt }
    }

    override fun deleteById(id: UUID) {
        store.deleteById(id)
    }
}
