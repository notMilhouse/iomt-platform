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
import org.tcc.api.domain.exception.ResourceNotFoundException
import org.tcc.api.domain.measurement.Measurement
import org.tcc.api.domain.measurement.MeasurementPage
import org.tcc.api.domain.measurement.MeasurementRepository
import org.tcc.api.domain.profile.ProfileRepository
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

class MeasurementServiceTest {

    private val measurementRepository: MeasurementRepository = mockk()
    private val profileRepository: ProfileRepository = mockk()
    private val service = MeasurementService(measurementRepository, profileRepository)

    @Test
    fun `createManualMeasurement validates profile existence and sets manual source`() {
        val profileId = UUID.randomUUID()
        val measuredAt = Instant.parse("2026-11-28T09:00:00Z")
        every { profileRepository.existsById(profileId) } returns true
        every { measurementRepository.save(any()) } answers { firstArg() }

        val response = service.createManualMeasurement(
            CreateMeasurementRequest(profileId = profileId, weightKg = BigDecimal("74.2"), measuredAt = measuredAt)
        )

        assertEquals(profileId, response.profileId)
        assertEquals(BigDecimal("74.20"), response.weightKg)
        assertEquals("manual", response.sourceDeviceId)
        assertNull(response.matchDistance)
        assertEquals(measuredAt, response.measuredAt)
    }

    @Test
    fun `createManualMeasurement throws ResourceNotFoundException when profile missing`() {
        val profileId = UUID.randomUUID()
        every { profileRepository.existsById(profileId) } returns false

        assertThrows(ResourceNotFoundException::class.java) {
            service.createManualMeasurement(
                CreateMeasurementRequest(profileId = profileId, weightKg = BigDecimal("70.00"))
            )
        }
    }

    @Test
    fun `listAll returns paginated responses`() {
        val profileId = UUID.randomUUID()
        val now = Instant.now()
        val measurement = Measurement.create(profileId, BigDecimal("75.50"), "sim-webcam-01", 0.22f, now, now)
        every { measurementRepository.findAll(profileId, null, null, 0, 10) } returns MeasurementPage(
            items = listOf(measurement),
            page = 0,
            size = 10,
            totalElements = 1
        )

        val page = service.listAll(profileId, null, null, PageRequest.of(0, 10))

        assertEquals(1L, page.totalElements)
        assertEquals(BigDecimal("75.50"), page.content[0].weightKg)
    }

    @Test
    fun `deleteMeasurement verifies existence before delete`() {
        val id = UUID.randomUUID()
        every { measurementRepository.existsById(id) } returns true
        every { measurementRepository.deleteById(id) } just runs

        service.deleteMeasurement(id)
        verify(exactly = 1) { measurementRepository.deleteById(id) }
    }
}
