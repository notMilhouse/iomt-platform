package org.tcc.api.infrastructure.persistence.adapter

import jakarta.persistence.criteria.Predicate
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.domain.Specification
import org.springframework.stereotype.Component
import org.tcc.api.domain.measurement.Measurement
import org.tcc.api.domain.measurement.MeasurementPage
import org.tcc.api.domain.measurement.MeasurementRepository
import org.tcc.api.infrastructure.persistence.entity.MeasurementJPAEntity
import org.tcc.api.infrastructure.persistence.entity.ProfileJPAEntity
import org.tcc.api.infrastructure.persistence.jpa.SpringDataMeasurementRepository
import java.time.Instant
import java.util.UUID

@Component
class JPAMeasurementRepository(
    private val springDataRepository: SpringDataMeasurementRepository
) : MeasurementRepository {

    override fun save(measurement: Measurement): Measurement {
        val saved = springDataRepository.save(MeasurementJPAEntity.fromDomain(measurement))
        return saved.toDomain()
    }

    override fun findById(id: UUID): Measurement? =
        springDataRepository.findById(id).map { it.toDomain() }.orElse(null)

    override fun findByIdAndHouseholdId(id: UUID, householdId: UUID): Measurement? =
        springDataRepository.findByIdAndHouseholdId(id, householdId)?.toDomain()

    override fun findByProfileId(profileId: UUID, from: Instant?, to: Instant?): List<Measurement> {
        val spec = buildFilterSpecification(profileId, from, to, householdId = null)
        val sort = Sort.by(Sort.Direction.DESC, "measuredAt")
        return springDataRepository.findAll(spec, sort).map { it.toDomain() }
    }

    override fun findAll(
        profileId: UUID?,
        from: Instant?,
        to: Instant?,
        page: Int,
        size: Int,
        householdId: UUID?
    ): MeasurementPage {
        val spec = buildFilterSpecification(profileId, from, to, householdId)
        val pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "measuredAt"))
        val result = springDataRepository.findAll(spec, pageable)
        return MeasurementPage(
            items = result.content.map { it.toDomain() },
            page = result.number,
            size = result.size,
            totalElements = result.totalElements
        )
    }

    override fun existsById(id: UUID): Boolean =
        springDataRepository.existsById(id)

    override fun existsByIdAndHouseholdId(id: UUID, householdId: UUID): Boolean =
        springDataRepository.existsByIdAndHouseholdId(id, householdId)

    override fun deleteById(id: UUID) {
        springDataRepository.deleteById(id)
    }

    private fun buildFilterSpecification(
        profileId: UUID?,
        from: Instant?,
        to: Instant?,
        householdId: UUID?
    ): Specification<MeasurementJPAEntity> = Specification { root, query, cb ->
        val predicates = mutableListOf<Predicate>()
        if (profileId != null) {
            predicates += cb.equal(root.get<UUID>("profileId"), profileId)
        }
        if (from != null) {
            predicates += cb.greaterThanOrEqualTo(root.get("measuredAt"), from)
        }
        if (to != null) {
            predicates += cb.lessThanOrEqualTo(root.get("measuredAt"), to)
        }
        if (householdId != null && query != null) {
            val subquery = query.subquery(UUID::class.java)
            val profileRoot = subquery.from(ProfileJPAEntity::class.java)
            subquery.select(profileRoot.get("id"))
                .where(cb.equal(profileRoot.get<UUID>("householdId"), householdId))
            predicates += root.get<UUID>("profileId").`in`(subquery)
        }
        cb.and(*predicates.toTypedArray())
    }
}
