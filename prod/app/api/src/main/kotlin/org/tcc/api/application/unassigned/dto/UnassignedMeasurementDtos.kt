package org.tcc.api.application.unassigned.dto

import jakarta.validation.constraints.NotNull
import org.tcc.api.domain.unassigned.UnassignedMeasurement
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

data class ClaimUnassignedMeasurementRequest(
    @field:NotNull(message = "Profile ID is required.")
    val profileId: UUID
)

data class UnassignedMeasurementResponse(
    val id: UUID,
    val deviceId: String,
    val weightKg: BigDecimal,
    val bestDistance: Float?,
    val candidateProfileId: UUID?,
    val candidateProfileName: String?,
    val measuredAt: Instant,
    val recordedAt: Instant,
    val expiresAt: Instant
) {
    companion object {
        fun from(
            measurement: UnassignedMeasurement,
            candidateProfileName: String? = null
        ): UnassignedMeasurementResponse = UnassignedMeasurementResponse(
            id = measurement.id,
            deviceId = measurement.deviceId,
            weightKg = measurement.weightKg,
            bestDistance = measurement.bestDistance,
            candidateProfileId = measurement.candidateProfileId,
            candidateProfileName = candidateProfileName,
            measuredAt = measurement.measuredAt,
            recordedAt = measurement.recordedAt,
            expiresAt = measurement.expiresAt
        )
    }
}
