package org.tcc.api.application.unassigned

import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.tcc.api.application.measurement.dto.MeasurementResponse
import org.tcc.api.application.metric.HealthMetricService
import org.tcc.api.application.unassigned.dto.UnassignedMeasurementResponse
import org.tcc.api.domain.exception.ResourceNotFoundException
import org.tcc.api.domain.measurement.Measurement
import org.tcc.api.domain.measurement.MeasurementRepository
import org.tcc.api.domain.profile.ProfileRepository
import org.tcc.api.domain.unassigned.UnassignedMeasurementRepository
import java.time.Instant
import java.util.UUID

@Service
class UnassignedMeasurementService(
    private val unassignedMeasurementRepository: UnassignedMeasurementRepository,
    private val measurementRepository: MeasurementRepository,
    private val profileRepository: ProfileRepository,
    private val healthMetricService: HealthMetricService
) {
    private val logger = LoggerFactory.getLogger(javaClass)

    @Transactional(readOnly = true)
    fun listByHousehold(householdId: UUID): List<UnassignedMeasurementResponse> {
        val entries = unassignedMeasurementRepository.findAllByHouseholdId(householdId)
        val profileNames = profileRepository.findAllSummariesByHouseholdId(householdId)
            .associate { it.profile.id to it.profile.name }

        return entries.map { entry ->
            UnassignedMeasurementResponse.from(
                measurement = entry,
                candidateProfileName = entry.candidateProfileId?.let { profileNames[it] }
            )
        }
    }

    @Transactional
    fun claim(householdId: UUID, id: UUID, profileId: UUID): MeasurementResponse {
        val unassigned = unassignedMeasurementRepository.findByIdAndHouseholdId(id, householdId)
            ?: throw ResourceNotFoundException("Unassigned measurement not found with id: $id")

        if (!profileRepository.existsByIdAndHouseholdId(profileId, householdId)) {
            throw ResourceNotFoundException("Profile not found with id: $profileId")
        }

        val measurement = Measurement.create(
            profileId = profileId,
            weightKg = unassigned.weightKg,
            sourceDeviceId = unassigned.deviceId,
            matchDistance = unassigned.bestDistance,
            measuredAt = unassigned.measuredAt,
            recordedAt = Instant.now()
        )
        val saved = measurementRepository.save(measurement)
        healthMetricService.recordWeightMetricForMeasurement(saved, matchModality = "manual_claim")
        unassignedMeasurementRepository.deleteById(unassigned.id)

        return MeasurementResponse.from(saved)
    }

    @Transactional
    fun delete(householdId: UUID, id: UUID) {
        val unassigned = unassignedMeasurementRepository.findByIdAndHouseholdId(id, householdId)
            ?: throw ResourceNotFoundException("Unassigned measurement not found with id: $id")
        unassignedMeasurementRepository.deleteById(unassigned.id)
    }

    @Scheduled(fixedRate = CLEANUP_INTERVAL_MS)
    @Transactional
    fun purgeExpiredMeasurements(): Long {
        val removed = unassignedMeasurementRepository.deleteExpired(Instant.now())
        if (removed > 0) {
            logger.info("Purged {} expired unassigned measurements", removed)
        }
        return removed
    }

    companion object {
        const val CLEANUP_INTERVAL_MS = 3_600_000L
    }
}
