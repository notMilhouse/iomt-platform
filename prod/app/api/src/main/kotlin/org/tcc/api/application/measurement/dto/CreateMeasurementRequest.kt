package org.tcc.api.application.measurement.dto

import jakarta.validation.constraints.DecimalMax
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

data class CreateMeasurementRequest(
    @field:NotNull(message = "Profile ID is required.")
    val profileId: UUID,

    @field:NotNull(message = "Weight in kg is required.")
    @field:DecimalMin(value = "0.01", message = "Weight must be at least 0.01 kg.")
    @field:DecimalMax(value = "999.99", message = "Weight must not exceed 999.99 kg.")
    val weightKg: BigDecimal,

    val measuredAt: Instant? = null
)
