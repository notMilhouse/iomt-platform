package org.tcc.api.infrastructure.persistence

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.tcc.api.domain.embedding.Embedding
import org.tcc.api.domain.embedding.EmbeddingRepository
import org.tcc.api.domain.measurement.Measurement
import org.tcc.api.domain.measurement.MeasurementRepository
import org.tcc.api.domain.profile.Profile
import org.tcc.api.domain.profile.ProfileRepository
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.utility.DockerImageName
import java.math.BigDecimal
import java.time.Instant
import kotlin.math.sqrt

@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
class PgVectorPersistenceIntegrationTest {

    companion object {
        private val pgVectorImage = DockerImageName.parse("pgvector/pgvector:pg17")
            .asCompatibleSubstituteFor("postgres")

        @Container
        @JvmStatic
        val postgres: PostgreSQLContainer<*> = PostgreSQLContainer(pgVectorImage)
            .withDatabaseName("smart_scale_test")
            .withUsername("test")
            .withPassword("test")

        @DynamicPropertySource
        @JvmStatic
        fun registerProperties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
            registry.add("app.mqtt.enabled") { "false" }
        }

        private fun unitVector(primaryIndex: Int, secondaryIndex: Int? = null, secondaryWeight: Float = 0.0f): FloatArray {
            val raw = FloatArray(512)
            raw[primaryIndex] = 1.0f
            if (secondaryIndex != null) {
                raw[secondaryIndex] = secondaryWeight
            }
            val norm = sqrt(raw.sumOf { (it * it).toDouble() }).toFloat()
            return FloatArray(512) { raw[it] / norm }
        }
    }

    @Autowired
    lateinit var profileRepository: ProfileRepository

    @Autowired
    lateinit var embeddingRepository: EmbeddingRepository

    @Autowired
    lateinit var measurementRepository: MeasurementRepository

    @Test
    fun `flyway schema, FloatArray persistence, HNSW cosine search, summaries, and cascade deletes work end-to-end`() {
        val modelV1 = "buffalo_s:w600k_mbf:v1"
        val otherModel = "other_model:v2"

        val alice = profileRepository.save(Profile.create("Alice"))
        val bob = profileRepository.save(Profile.create("Bob"))

        val aliceVec = unitVector(primaryIndex = 0)
        val bobVec = unitVector(primaryIndex = 1)
        val bobOtherModelVec = unitVector(primaryIndex = 2)

        val savedAliceEmb = embeddingRepository.save(
            Embedding.create(alice.id, aliceVec, modelV1, 0.96f)
        )
        embeddingRepository.save(Embedding.create(bob.id, bobVec, modelV1, 0.92f))
        embeddingRepository.save(Embedding.create(bob.id, bobOtherModelVec, otherModel, 0.90f))

        // Verify FloatArray roundtrip
        val fetchedAliceEmb = embeddingRepository.findById(savedAliceEmb.id)
        assertNotNull(fetchedAliceEmb)
        assertEquals(512, fetchedAliceEmb!!.featureVector.size)
        assertEquals(1.0f, fetchedAliceEmb.featureVector[0], 1e-5f)

        // Match within cosine distance threshold 0.45
        val closeQuery = unitVector(primaryIndex = 0, secondaryIndex = 10, secondaryWeight = 0.2f)
        val match = embeddingRepository.findClosestMatch(closeQuery, modelV1, 0.45)
        assertNotNull(match)
        assertEquals(alice.id, match!!.profileId)
        assertEquals("Alice", match.profileName)
        assertTrue(match.cosineDistance < 0.05f)

        // Orthogonal query exceeds threshold 0.45 -> rejected as null, bestDistance ~ 1.0
        val orthogonalQuery = unitVector(primaryIndex = 100)
        val unmatched = embeddingRepository.findClosestMatch(orthogonalQuery, modelV1, 0.45)
        assertNull(unmatched)
        val bestDist = embeddingRepository.findBestDistance(orthogonalQuery, modelV1)
        assertNotNull(bestDist)
        assertTrue(bestDist!! > 0.95f)

        // Model version isolation: vector matching otherModel must not match under modelV1
        val otherModelQuery = unitVector(primaryIndex = 2)
        assertNull(embeddingRepository.findClosestMatch(otherModelQuery, modelV1, 0.45))
        val isolatedMatch = embeddingRepository.findClosestMatch(otherModelQuery, otherModel, 0.45)
        assertNotNull(isolatedMatch)
        assertEquals(bob.id, isolatedMatch!!.profileId)

        // Measurements chronological ordering & profile summary counts
        val t1 = Instant.parse("2026-11-20T08:00:00Z")
        val t2 = Instant.parse("2026-11-25T08:00:00Z")
        measurementRepository.save(Measurement.create(alice.id, BigDecimal("65.50"), "manual", null, t1, t1))
        measurementRepository.save(Measurement.create(alice.id, BigDecimal("65.10"), "sim-webcam-01", 0.12f, t2, t2))

        val aliceMeasurements = measurementRepository.findByProfileId(alice.id)
        assertEquals(2, aliceMeasurements.size)
        assertEquals(t2, aliceMeasurements[0].measuredAt)
        assertEquals(t1, aliceMeasurements[1].measuredAt)

        val aliceSummary = profileRepository.findSummaryById(alice.id)
        assertNotNull(aliceSummary)
        assertEquals(1L, aliceSummary!!.embeddingCount)
        assertEquals(2L, aliceSummary.measurementCount)

        // Cascade delete on profile removes embeddings and measurements
        profileRepository.deleteById(alice.id)
        assertTrue(embeddingRepository.findByProfileId(alice.id).isEmpty())
        assertTrue(measurementRepository.findByProfileId(alice.id).isEmpty())

        // Clean up remaining profile
        profileRepository.deleteById(bob.id)
    }
}
