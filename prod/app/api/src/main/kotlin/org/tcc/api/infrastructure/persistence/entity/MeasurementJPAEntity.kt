package org.tcc.api.infrastructure.persistence.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import org.hibernate.annotations.OnDelete
import org.hibernate.annotations.OnDeleteAction
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "profile_measurement")
class MeasurementJPAEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", columnDefinition = "uuid", nullable = false)
    var id: UUID? = null,

    @Column(name = "weight_value", precision = 5, scale = 2, nullable = false)
    var weightValue: BigDecimal,

    @Column(name = "measured_at")
    var measuredAt: Instant = Instant.now(),

    @Column(name = "recorded_at")
    var recordedAt: Instant = Instant.now(),

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "profile_id", nullable = false)
    var profile: ProfileJPAEntity
)
