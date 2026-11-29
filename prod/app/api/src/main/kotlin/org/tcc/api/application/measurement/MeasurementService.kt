package org.tcc.api.application.measurement

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.tcc.api.application.measurement.dto.CreateMeasurementRequest
import org.tcc.api.application.measurement.dto.MeasurementResponse
import org.tcc.api.domain.measurement.Measurement
import org.tcc.api.domain.measurement.MeasurementRepository
import org.tcc.api.domain.profile.ProfileRepository
import java.time.Instant
import java.util.UUID

@Service
@Transactional
class MeasurementService(
    private val measurementRepository: MeasurementRepository,
    private val profileRepository: ProfileRepository
) {

    fun createMeasurement(request: CreateMeasurementRequest): MeasurementResponse {
        val profileId = request.profileId

        profileRepository.findById(profileId)
            ?: throw NoSuchElementException("Profile not found with id: $profileId")

        val now = Instant.now()
        val measurement = Measurement(
            profileId = profileId,
            weightValue = request.value,
            measuredAt = request.measuredAt ?: now,
            recordedAt = now
        )

        val savedMeasurement = measurementRepository.save(measurement)
        return savedMeasurement.toResponse()
    }

    @Transactional(readOnly = true)
    fun getMeasurementById(id: UUID): MeasurementResponse? {
        return measurementRepository.findById(id)?.toResponse()
    }

    @Transactional(readOnly = true)
    fun getMeasurementsByProfileId(profileId: UUID): List<MeasurementResponse> {
        return measurementRepository.findByProfileId(profileId)
            .map { it.toResponse() }
    }

    @Transactional(readOnly = true)
    fun getAllMeasurements(): List<MeasurementResponse> {
        return measurementRepository.findAll().map { it.toResponse() }
    }

    fun deleteById(id: UUID): Boolean {
        return measurementRepository.deleteById(id)
    }

    private fun Measurement.toResponse() = MeasurementResponse(
        id = this.id,
        value = this.weightValue,
        profileId = this.profileId,
        measuredAt = this.measuredAt,
        recordedAt = this.recordedAt
    )
}
