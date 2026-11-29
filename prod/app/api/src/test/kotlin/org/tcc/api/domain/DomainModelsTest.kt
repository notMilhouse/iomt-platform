package org.tcc.api.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.tcc.api.domain.embedding.Embedding
import org.tcc.api.domain.measurement.Measurement
import org.tcc.api.domain.profile.Profile
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID
import kotlin.math.sqrt

class DomainModelsTest {

    @Test
    fun `profile trims display name and enforces non-blank and max length`() {
        val profile = Profile.create("  Gabriel  ")
        assertEquals("Gabriel", profile.name)

        val renamed = profile.rename("  Gabriel S. ")
        assertEquals("Gabriel S.", renamed.name)

        assertThrows(IllegalArgumentException::class.java) {
            Profile.create("   ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            Profile.create("a".repeat(101))
        }
    }

    @Test
    fun `measurement enforces positive weight bounds and rounds to 2 decimals`() {
        val profileId = UUID.randomUUID()
        val measurement = Measurement.create(
            profileId = profileId,
            weightKg = BigDecimal("78.654"),
            sourceDeviceId = "sim-webcam-01",
            matchDistance = 0.24f,
            measuredAt = Instant.parse("2026-11-28T10:00:00Z")
        )
        assertEquals(BigDecimal("78.65"), measurement.weightKg)

        assertThrows(IllegalArgumentException::class.java) {
            Measurement.create(profileId, BigDecimal("0.00"), "manual", null, Instant.now())
        }
        assertThrows(IllegalArgumentException::class.java) {
            Measurement.create(profileId, BigDecimal("1000.00"), "manual", null, Instant.now())
        }
        assertThrows(IllegalArgumentException::class.java) {
            Measurement.create(profileId, BigDecimal("70.00"), "sim-webcam-01", 2.5f, Instant.now())
        }
    }

    @Test
    fun `embedding enforces 512 dimensions, finite values, non-zero norm, and content equality`() {
        val profileId = UUID.randomUUID()
        val vector = normalizedVector(512, seedIndex = 0)
        val now = Instant.now()
        val id = UUID.randomUUID()

        val first = Embedding(id, profileId, vector.copyOf(), "buffalo_s:w600k_mbf:v1", 0.95f, now)
        val second = Embedding(id, profileId, vector.copyOf(), "buffalo_s:w600k_mbf:v1", 0.95f, now)
        assertEquals(first, second)
        assertEquals(first.hashCode(), second.hashCode())

        val different = Embedding(id, profileId, normalizedVector(512, seedIndex = 1), "buffalo_s:w600k_mbf:v1", 0.95f, now)
        assertNotEquals(first, different)

        assertThrows(IllegalArgumentException::class.java) {
            Embedding.create(profileId, FloatArray(128) { 1f }, "buffalo_s:w600k_mbf:v1", 0.9f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            Embedding.create(profileId, FloatArray(512) { 0f }, "buffalo_s:w600k_mbf:v1", 0.9f)
        }
        val nanVector = vector.copyOf().apply { this[10] = Float.NaN }
        assertThrows(IllegalArgumentException::class.java) {
            Embedding.create(profileId, nanVector, "buffalo_s:w600k_mbf:v1", 0.9f)
        }
    }

    companion object {
        fun normalizedVector(size: Int = 512, seedIndex: Int = 0): FloatArray {
            val array = FloatArray(size)
            array[seedIndex % size] = 1.0f
            val norm = sqrt(array.sumOf { (it * it).toDouble() }).toFloat()
            return FloatArray(size) { array[it] / norm }
        }
    }
}
