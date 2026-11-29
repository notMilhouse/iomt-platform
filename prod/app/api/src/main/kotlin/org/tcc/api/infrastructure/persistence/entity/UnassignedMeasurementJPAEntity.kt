package org.tcc.api.infrastructure.persistence.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.tcc.api.domain.unassigned.UnassignedMeasurement
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "unassigned_measurement")
class UnassignedMeasurementJPAEntity(
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    val id: UUID,

    @Column(name = "household_id", nullable = false)
    val householdId: UUID,

    @Column(name = "device_id", nullable = false, length = 64)
    val deviceId: String,

    @Column(name = "weight_value", nullable = false, precision = 5, scale = 2)
    val weightValue: BigDecimal,

    @Column(name = "best_distance")
    val bestDistance: Float?,

    @Column(name = "candidate_profile_id")
    val candidateProfileId: UUID?,

    @Column(name = "measured_at", nullable = false)
    val measuredAt: Instant,

    @Column(name = "recorded_at", nullable = false, updatable = false)
    val recordedAt: Instant,

    @Column(name = "expires_at", nullable = false)
    val expiresAt: Instant
) {
    fun toDomain(): UnassignedMeasurement = UnassignedMeasurement(
        id = id,
        householdId = householdId,
        deviceId = deviceId,
        weightKg = weightValue,
        bestDistance = bestDistance,
        candidateProfileId = candidateProfileId,
        measuredAt = measuredAt,
        recordedAt = recordedAt,
        expiresAt = expiresAt
    )

    companion object {
        fun fromDomain(measurement: UnassignedMeasurement): UnassignedMeasurementJPAEntity =
            UnassignedMeasurementJPAEntity(
                id = measurement.id,
                householdId = measurement.householdId,
                deviceId = measurement.deviceId,
                weightValue = measurement.weightKg,
                bestDistance = measurement.bestDistance,
                candidateProfileId = measurement.candidateProfileId,
                measuredAt = measurement.measuredAt,
                recordedAt = measurement.recordedAt,
                expiresAt = measurement.expiresAt
            )
    }
}
