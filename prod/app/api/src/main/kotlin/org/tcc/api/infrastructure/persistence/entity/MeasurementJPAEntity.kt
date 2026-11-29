package org.tcc.api.infrastructure.persistence.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.tcc.api.domain.measurement.Measurement
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "profile_measurement")
class MeasurementJPAEntity(
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    val id: UUID,

    @Column(name = "profile_id", nullable = false)
    val profileId: UUID,

    @Column(name = "weight_value", nullable = false, precision = 5, scale = 2)
    val weightValue: BigDecimal,

    @Column(name = "source_device_id", length = 64)
    val sourceDeviceId: String?,

    @Column(name = "match_distance")
    val matchDistance: Float?,

    @Column(name = "measured_at", nullable = false)
    val measuredAt: Instant,

    @Column(name = "recorded_at", nullable = false, updatable = false)
    val recordedAt: Instant
) {
    fun toDomain(): Measurement = Measurement(
        id = id,
        profileId = profileId,
        weightKg = weightValue,
        sourceDeviceId = sourceDeviceId,
        matchDistance = matchDistance,
        measuredAt = measuredAt,
        recordedAt = recordedAt
    )

    companion object {
        fun fromDomain(measurement: Measurement): MeasurementJPAEntity = MeasurementJPAEntity(
            id = measurement.id,
            profileId = measurement.profileId,
            weightValue = measurement.weightKg,
            sourceDeviceId = measurement.sourceDeviceId,
            matchDistance = measurement.matchDistance,
            measuredAt = measurement.measuredAt,
            recordedAt = measurement.recordedAt
        )
    }
}
