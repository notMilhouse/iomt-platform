package org.tcc.api.application.measurement.dto

import jakarta.validation.constraints.DecimalMax
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.NotNull
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

data class CreateMeasurementRequest(
    @field:NotNull(message = "Weight value is required")
    @field:DecimalMin(value = "0.01", message = "Weight value must be positive")
    @field:DecimalMax(value = "999.99", message = "Weight value must not exceed 999.99")
    val value: BigDecimal,

    @field:NotNull(message = "Profile ID is required")
    val profileId: UUID,

    val measuredAt: Instant? = null
)
