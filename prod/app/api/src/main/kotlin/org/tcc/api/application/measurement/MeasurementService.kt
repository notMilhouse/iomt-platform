package org.tcc.api.application.measurement

import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.tcc.api.application.measurement.dto.CreateMeasurementRequest
import org.tcc.api.application.measurement.dto.MeasurementResponse
import org.tcc.api.application.metric.HealthMetricService
import org.tcc.api.domain.auth.Household
import org.tcc.api.domain.exception.ResourceNotFoundException
import org.tcc.api.domain.measurement.Measurement
import org.tcc.api.domain.measurement.MeasurementRepository
import org.tcc.api.domain.profile.ProfileRepository
import java.time.Instant
import java.util.UUID

@Service
class MeasurementService(
    private val measurementRepository: MeasurementRepository,
    private val profileRepository: ProfileRepository,
    private val healthMetricService: HealthMetricService
) {

    @Transactional
    fun createManualMeasurement(
        request: CreateMeasurementRequest,
        householdId: UUID = Household.DEFAULT_HOUSEHOLD_ID
    ): MeasurementResponse {
        if (!profileRepository.existsByIdAndHouseholdId(request.profileId, householdId)) {
            throw ResourceNotFoundException("Profile not found with id: ${request.profileId}")
        }

        val now = Instant.now()
        val measurement = Measurement.create(
            profileId = request.profileId,
            weightKg = request.weightKg,
            sourceDeviceId = Measurement.MANUAL_SOURCE_DEVICE_ID,
            matchDistance = null,
            measuredAt = request.measuredAt ?: now,
            recordedAt = now
        )

        val saved = measurementRepository.save(measurement)
        healthMetricService.recordWeightMetricForMeasurement(saved)
        return MeasurementResponse.from(saved)
    }

    @Transactional(readOnly = true)
    fun getMeasurement(
        id: UUID,
        householdId: UUID = Household.DEFAULT_HOUSEHOLD_ID
    ): MeasurementResponse {
        val measurement = measurementRepository.findByIdAndHouseholdId(id, householdId)
            ?: throw ResourceNotFoundException("Measurement not found with id: $id")
        return MeasurementResponse.from(measurement)
    }

    @Transactional(readOnly = true)
    fun listByProfile(
        profileId: UUID,
        from: Instant? = null,
        to: Instant? = null,
        householdId: UUID = Household.DEFAULT_HOUSEHOLD_ID
    ): List<MeasurementResponse> {
        if (!profileRepository.existsByIdAndHouseholdId(profileId, householdId)) {
            throw ResourceNotFoundException("Profile not found with id: $profileId")
        }
        return measurementRepository.findByProfileId(profileId, from, to).map(MeasurementResponse::from)
    }

    @Transactional(readOnly = true)
    fun listAll(
        profileId: UUID? = null,
        from: Instant? = null,
        to: Instant? = null,
        pageable: Pageable,
        householdId: UUID = Household.DEFAULT_HOUSEHOLD_ID
    ): Page<MeasurementResponse> {
        if (profileId != null && !profileRepository.existsByIdAndHouseholdId(profileId, householdId)) {
            throw ResourceNotFoundException("Profile not found with id: $profileId")
        }

        val result = measurementRepository.findAll(
            profileId = profileId,
            from = from,
            to = to,
            page = pageable.pageNumber,
            size = pageable.pageSize,
            householdId = householdId
        )
        val responses = result.items.map(MeasurementResponse::from)
        return PageImpl(responses, pageable, result.totalElements)
    }

    @Transactional
    fun deleteMeasurement(
        id: UUID,
        householdId: UUID = Household.DEFAULT_HOUSEHOLD_ID
    ) {
        if (!measurementRepository.existsByIdAndHouseholdId(id, householdId)) {
            throw ResourceNotFoundException("Measurement not found with id: $id")
        }
        measurementRepository.deleteById(id)
    }
}
