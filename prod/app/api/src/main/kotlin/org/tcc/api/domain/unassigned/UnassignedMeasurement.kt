package org.tcc.api.domain.unassigned

import org.tcc.api.domain.measurement.Measurement
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

data class UnassignedMeasurement(
    val id: UUID,
    val householdId: UUID,
    val deviceId: String,
    val weightKg: BigDecimal,
    val bestDistance: Float?,
    val candidateProfileId: UUID?,
    val measuredAt: Instant,
    val recordedAt: Instant,
    val expiresAt: Instant
) {
    init {
        require(deviceId.isNotBlank() && deviceId.length <= Measurement.MAX_DEVICE_ID_LENGTH) {
            "Device ID must be non-blank and at most ${Measurement.MAX_DEVICE_ID_LENGTH} characters."
        }
        require(weightKg > BigDecimal.ZERO && weightKg <= Measurement.MAX_WEIGHT_KG) {
            "Weight must be between 0 and ${Measurement.MAX_WEIGHT_KG} kg."
        }
    }

    companion object {
        const val RETENTION_DAYS = 7L

        fun create(
            householdId: UUID,
            deviceId: String,
            weightKg: BigDecimal,
            bestDistance: Float?,
            candidateProfileId: UUID?,
            measuredAt: Instant,
            recordedAt: Instant = Instant.now(),
            expiresAt: Instant = recordedAt.plus(RETENTION_DAYS, ChronoUnit.DAYS)
        ): UnassignedMeasurement = UnassignedMeasurement(
            id = UUID.randomUUID(),
            householdId = householdId,
            deviceId = deviceId.trim(),
            weightKg = weightKg.setScale(Measurement.WEIGHT_SCALE, RoundingMode.HALF_UP),
            bestDistance = bestDistance,
            candidateProfileId = candidateProfileId,
            measuredAt = measuredAt,
            recordedAt = recordedAt,
            expiresAt = expiresAt
        )
    }
}

interface UnassignedMeasurementRepository {
    fun save(measurement: UnassignedMeasurement): UnassignedMeasurement
    fun findByIdAndHouseholdId(id: UUID, householdId: UUID): UnassignedMeasurement?
    fun findAllByHouseholdId(householdId: UUID): List<UnassignedMeasurement>
    fun deleteById(id: UUID)
    fun deleteExpired(now: Instant): Long
}
