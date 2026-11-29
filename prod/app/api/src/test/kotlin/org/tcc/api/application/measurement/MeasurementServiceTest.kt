package org.tcc.api.application.measurement

import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.springframework.data.domain.PageRequest
import org.tcc.api.application.measurement.dto.CreateMeasurementRequest
import org.tcc.api.application.metric.HealthMetricService
import org.tcc.api.domain.auth.Household
import org.tcc.api.domain.exception.ResourceNotFoundException
import org.tcc.api.domain.measurement.Measurement
import org.tcc.api.domain.measurement.MeasurementPage
import org.tcc.api.domain.measurement.MeasurementRepository
import org.tcc.api.domain.metric.HealthMetric
import org.tcc.api.domain.profile.ProfileRepository
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

class MeasurementServiceTest {

    private val householdId = Household.DEFAULT_HOUSEHOLD_ID
    private val measurementRepository: MeasurementRepository = mockk()
    private val profileRepository: ProfileRepository = mockk()
    private val healthMetricService: HealthMetricService = mockk()
    private val service = MeasurementService(measurementRepository, profileRepository, healthMetricService)

    @Test
    fun `createManualMeasurement validates profile existence, sets manual source, and records WEIGHT_KG metric`() {
        val profileId = UUID.randomUUID()
        val measuredAt = Instant.parse("2026-11-28T09:00:00Z")
        every { profileRepository.existsByIdAndHouseholdId(profileId, householdId) } returns true
        every { measurementRepository.save(any()) } answers { firstArg() }
        every { healthMetricService.recordWeightMetricForMeasurement(any(), any(), any()) } answers {
            val m = firstArg<Measurement>()
            HealthMetric.create(
                profileId = m.profileId,
                metricType = HealthMetric.TYPE_WEIGHT_KG,
                metricValue = m.weightKg.toDouble(),
                unit = HealthMetric.UNIT_KG,
                measuredAt = m.measuredAt
            )
        }

        val response = service.createManualMeasurement(
            CreateMeasurementRequest(profileId = profileId, weightKg = BigDecimal("74.2"), measuredAt = measuredAt),
            householdId
        )

        assertEquals(profileId, response.profileId)
        assertEquals(BigDecimal("74.20"), response.weightKg)
        assertEquals("manual", response.sourceDeviceId)
        assertNull(response.matchDistance)
        assertEquals(measuredAt, response.measuredAt)
        verify(exactly = 1) { healthMetricService.recordWeightMetricForMeasurement(any(), null, null) }
    }

    @Test
    fun `createManualMeasurement throws ResourceNotFoundException when profile missing in household`() {
        val profileId = UUID.randomUUID()
        every { profileRepository.existsByIdAndHouseholdId(profileId, householdId) } returns false

        assertThrows(ResourceNotFoundException::class.java) {
            service.createManualMeasurement(
                CreateMeasurementRequest(profileId = profileId, weightKg = BigDecimal("70.00")),
                householdId
            )
        }
    }

    @Test
    fun `listAll returns paginated household responses`() {
        val profileId = UUID.randomUUID()
        val now = Instant.now()
        val measurement = Measurement.create(profileId, BigDecimal("75.50"), "sim-webcam-01", 0.22f, now, now)
        every { profileRepository.existsByIdAndHouseholdId(profileId, householdId) } returns true
        every { measurementRepository.findAll(profileId, null, null, 0, 10, householdId) } returns MeasurementPage(
            items = listOf(measurement),
            page = 0,
            size = 10,
            totalElements = 1
        )

        val page = service.listAll(profileId, null, null, PageRequest.of(0, 10), householdId)

        assertEquals(1L, page.totalElements)
        assertEquals(BigDecimal("75.50"), page.content[0].weightKg)
    }

    @Test
    fun `deleteMeasurement verifies existence in household before delete`() {
        val id = UUID.randomUUID()
        every { measurementRepository.existsByIdAndHouseholdId(id, householdId) } returns true
        every { measurementRepository.deleteById(id) } just runs

        service.deleteMeasurement(id, householdId)
        verify(exactly = 1) { measurementRepository.deleteById(id) }
    }
}
