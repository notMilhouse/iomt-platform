package org.tcc.api.application.measurement.dto

import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

data class MeasurementResponse(
    val id: UUID,
    val value: BigDecimal,
    val profileId: UUID,
    val measuredAt: Instant,
    val recordedAt: Instant
)
