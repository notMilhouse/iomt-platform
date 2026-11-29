package org.tcc.api.domain.measurement

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.util.UUID

data class Measurement(
    val id: UUID,
    val profileId: UUID,
    val weightKg: BigDecimal,
    val sourceDeviceId: String?,
    val matchDistance: Float?,
    val measuredAt: Instant,
    val recordedAt: Instant
) {
    init {
        require(weightKg > BigDecimal.ZERO) { "Weight must be greater than 0 kg." }
        require(weightKg <= MAX_WEIGHT_KG) { "Weight must not exceed $MAX_WEIGHT_KG kg." }
        require(weightKg.scale() <= WEIGHT_SCALE) { "Weight precision must not exceed $WEIGHT_SCALE decimal places." }
        if (sourceDeviceId != null) {
            require(sourceDeviceId.isNotBlank()) { "Source device ID must not be blank when provided." }
            require(sourceDeviceId.length <= MAX_DEVICE_ID_LENGTH) {
                "Source device ID must not exceed $MAX_DEVICE_ID_LENGTH characters."
            }
        }
        if (matchDistance != null) {
            require(matchDistance.isFinite() && matchDistance >= 0.0f && matchDistance <= 2.0f) {
                "Match distance must be a finite value between 0.0 and 2.0."
            }
        }
    }

    companion object {
        val MAX_WEIGHT_KG: BigDecimal = BigDecimal("999.99")
        const val WEIGHT_SCALE = 2
        const val MAX_DEVICE_ID_LENGTH = 64
        const val MANUAL_SOURCE_DEVICE_ID = "manual"

        fun create(
            profileId: UUID,
            weightKg: BigDecimal,
            sourceDeviceId: String?,
            matchDistance: Float?,
            measuredAt: Instant,
            recordedAt: Instant = Instant.now()
        ): Measurement {
            val scaledWeight = weightKg.setScale(WEIGHT_SCALE, RoundingMode.HALF_UP)
            return Measurement(
                id = UUID.randomUUID(),
                profileId = profileId,
                weightKg = scaledWeight,
                sourceDeviceId = sourceDeviceId?.trim(),
                matchDistance = matchDistance,
                measuredAt = measuredAt,
                recordedAt = recordedAt
            )
        }
    }
}

data class MeasurementPage(
    val items: List<Measurement>,
    val page: Int,
    val size: Int,
    val totalElements: Long
)
