package org.tcc.api.infrastructure.persistence.cassandra

import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.tcc.api.domain.metric.HealthMetric
import org.tcc.api.domain.metric.HealthMetricRepository
import org.tcc.api.infrastructure.persistence.adapter.JPAHealthMetricRepository
import org.tcc.api.infrastructure.persistence.jpa.SpringDataHealthMetricRepository
import java.time.Instant
import java.util.UUID

class CassandraHealthMetricRepositoryTest {

    private val store = mockk<CassandraMetricStore>()
    private val repository = CassandraHealthMetricRepository(store)

    @Test
    fun `save and saveAll delegate to CassandraMetricStore`() {
        val profileId = UUID.randomUUID()
        val m1 = HealthMetric.create(
            profileId = profileId,
            metricType = "WEIGHT_KG",
            metricValue = 72.4,
            unit = "kg",
            measuredAt = Instant.parse("2026-01-01T10:00:00Z")
        )
        val m2 = HealthMetric.create(
            profileId = profileId,
            metricType = "SPO2_PCT",
            metricValue = 98.0,
            unit = "%",
            measuredAt = Instant.parse("2026-01-01T10:05:00Z")
        )
        every { store.upsert(any()) } just runs

        assertEquals(m1, repository.save(m1))
        assertEquals(listOf(m1, m2), repository.saveAll(listOf(m1, m2)))
        verify(exactly = 3) { store.upsert(any()) }
    }

    @Test
    fun `findById and deleteById delegate cleanly`() {
        val metric = HealthMetric.create(
            profileId = UUID.randomUUID(),
            metricType = "HEART_RATE_BPM",
            metricValue = 68.0,
            unit = "bpm",
            measuredAt = Instant.parse("2026-01-01T10:00:00Z")
        )
        every { store.findById(metric.id) } returns metric
        every { store.findById(not(metric.id)) } returns null
        every { store.deleteById(metric.id) } just runs

        assertEquals(metric, repository.findById(metric.id))
        assertNull(repository.findById(UUID.randomUUID()))

        repository.deleteById(metric.id)
        verify(exactly = 1) { store.deleteById(metric.id) }
    }

    @Test
    fun `findByProfileId normalizes metricType and sorts descending by measuredAt`() {
        val profileId = UUID.randomUUID()
        val older = HealthMetric.create(
            profileId = profileId,
            metricType = "WEIGHT_KG",
            metricValue = 70.0,
            unit = "kg",
            measuredAt = Instant.parse("2026-01-01T08:00:00Z")
        )
        val newer = HealthMetric.create(
            profileId = profileId,
            metricType = "WEIGHT_KG",
            metricValue = 70.5,
            unit = "kg",
            measuredAt = Instant.parse("2026-01-01T12:00:00Z")
        )
        every { store.queryByProfile(profileId, "WEIGHT_KG", null, null) } returns listOf(older, newer)

        val result = repository.findByProfileId(profileId, metricType = " weight_kg ")
        assertEquals(listOf(newer, older), result)
    }

    @Test
    fun `findByClusterIds returns empty without querying when clusterIds is empty`() {
        val result = repository.findByClusterIds(emptyList())
        assertTrue(result.isEmpty())
        verify(exactly = 0) { store.queryByClusters(any(), any(), any(), any()) }
    }

    @Test
    fun `findByClusterIds normalizes metricType and sorts descending`() {
        val c1 = UUID.randomUUID()
        val c2 = UUID.randomUUID()
        val profileId = UUID.randomUUID()
        val m1 = HealthMetric.create(
            profileId = profileId,
            clusterId = c1,
            metricType = "SPO2_PCT",
            metricValue = 97.0,
            unit = "%",
            measuredAt = Instant.parse("2026-01-01T09:00:00Z")
        )
        val m2 = HealthMetric.create(
            profileId = profileId,
            clusterId = c2,
            metricType = "SPO2_PCT",
            metricValue = 99.0,
            unit = "%",
            measuredAt = Instant.parse("2026-01-01T11:00:00Z")
        )
        every { store.queryByClusters(listOf(c1, c2), "SPO2_PCT", null, null) } returns listOf(m1, m2)

        val result = repository.findByClusterIds(listOf(c1, c2), metricType = "spo2_pct")
        assertEquals(listOf(m2, m1), result)
    }

    @Test
    fun `conditional bean selects JPA by default and Cassandra when enabled`() {
        val runner = ApplicationContextRunner()
            .withUserConfiguration(AdapterTestConfig::class.java)

        runner.run { ctx ->
            assertTrue(ctx.getBean(HealthMetricRepository::class.java) is JPAHealthMetricRepository)
        }

        runner.withPropertyValues("app.storage.timeseries=cassandra").run { ctx ->
            assertTrue(ctx.getBean(HealthMetricRepository::class.java) is CassandraHealthMetricRepository)
        }
    }

    @Configuration
    class AdapterTestConfig {
        @Bean
        fun springDataHealthMetricRepository(): SpringDataHealthMetricRepository = mockk(relaxed = true)

        @Bean
        fun cassandraMetricStore(): CassandraMetricStore = mockk(relaxed = true)

        @Bean
        @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
            name = ["app.storage.timeseries"],
            havingValue = "postgres",
            matchIfMissing = true
        )
        fun jpaHealthMetricRepository(repo: SpringDataHealthMetricRepository): JPAHealthMetricRepository =
            JPAHealthMetricRepository(repo)

        @Bean
        @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
            name = ["app.storage.timeseries"],
            havingValue = "cassandra"
        )
        fun cassandraHealthMetricRepository(store: CassandraMetricStore): CassandraHealthMetricRepository =
            CassandraHealthMetricRepository(store)
    }
}
