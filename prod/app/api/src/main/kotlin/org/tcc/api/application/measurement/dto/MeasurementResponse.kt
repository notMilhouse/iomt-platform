package org.tcc.api.application.measurement.dto

import org.tcc.api.domain.measurement.Measurement
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

data class MeasurementResponse(
    val id: UUID,
    val profileId: UUID,
    val weightKg: BigDecimal,
    val sourceDeviceId: String?,
    val matchDistance: Float?,
    val measuredAt: Instant,
    val recordedAt: Instant
) {
    companion object {
        fun from(measurement: Measurement): MeasurementResponse = MeasurementResponse(
            id = measurement.id,
            profileId = measurement.profileId,
            weightKg = measurement.weightKg,
            sourceDeviceId = measurement.sourceDeviceId,
            matchDistance = measurement.matchDistance,
            measuredAt = measurement.measuredAt,
            recordedAt = measurement.recordedAt
        )
    }
}
