package org.tcc.api.domain.measurement

import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

data class Measurement(
    val id: UUID = UUID.randomUUID(),
    val profileId: UUID,
    val weightValue: BigDecimal,
    val measuredAt: Instant = Instant.now(),
    val recordedAt: Instant = Instant.now()
) {
    init {
        require(weightValue > BigDecimal.ZERO) { "Weight value must be greater than zero" }
        require(weightValue <= MAX_WEIGHT_KG) { "Weight value cannot exceed $MAX_WEIGHT_KG kg" }
    }

    companion object {
        val MAX_WEIGHT_KG: BigDecimal = BigDecimal("999.99")
    }
}
