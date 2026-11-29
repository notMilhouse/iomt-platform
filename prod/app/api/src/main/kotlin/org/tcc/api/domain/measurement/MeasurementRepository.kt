package org.tcc.api.domain.measurement

import java.time.Instant
import java.util.UUID

interface MeasurementRepository {
    fun save(measurement: Measurement): Measurement
    fun findById(id: UUID): Measurement?
    fun findByIdAndHouseholdId(id: UUID, householdId: UUID): Measurement?
    fun findByProfileId(profileId: UUID, from: Instant? = null, to: Instant? = null): List<Measurement>
    fun findAll(
        profileId: UUID? = null,
        from: Instant? = null,
        to: Instant? = null,
        page: Int = 0,
        size: Int = 20,
        householdId: UUID? = null
    ): MeasurementPage
    fun existsById(id: UUID): Boolean
    fun existsByIdAndHouseholdId(id: UUID, householdId: UUID): Boolean
    fun deleteById(id: UUID)
}
