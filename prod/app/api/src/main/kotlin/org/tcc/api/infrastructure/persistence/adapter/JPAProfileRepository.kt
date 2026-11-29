package org.tcc.api.infrastructure.persistence.adapter

import org.springframework.stereotype.Component
import org.tcc.api.domain.profile.Profile
import org.tcc.api.domain.profile.ProfileRepository
import org.tcc.api.domain.profile.ProfileSummary
import org.tcc.api.infrastructure.persistence.entity.ProfileJPAEntity
import org.tcc.api.infrastructure.persistence.jpa.SpringDataProfileRepository
import java.util.UUID

@Component
class JPAProfileRepository(
    private val springDataRepository: SpringDataProfileRepository
) : ProfileRepository {

    override fun save(profile: Profile): Profile {
        val saved = springDataRepository.save(ProfileJPAEntity.fromDomain(profile))
        return saved.toDomain()
    }

    override fun findById(id: UUID): Profile? =
        springDataRepository.findById(id).map { it.toDomain() }.orElse(null)

    override fun findByIdAndHouseholdId(id: UUID, householdId: UUID): Profile? =
        springDataRepository.findByIdAndHouseholdId(id, householdId)?.toDomain()

    override fun findSummaryById(id: UUID): ProfileSummary? =
        springDataRepository.findSummaryById(id)?.toDomain()

    override fun findSummaryByIdAndHouseholdId(id: UUID, householdId: UUID): ProfileSummary? =
        springDataRepository.findSummaryByIdAndHouseholdId(id, householdId)?.toDomain()

    override fun findAllSummaries(): List<ProfileSummary> =
        springDataRepository.findAllSummaries().map { it.toDomain() }

    override fun findAllSummariesByHouseholdId(householdId: UUID): List<ProfileSummary> =
        springDataRepository.findAllSummariesByHouseholdId(householdId).map { it.toDomain() }

    override fun existsById(id: UUID): Boolean =
        springDataRepository.existsById(id)

    override fun existsByIdAndHouseholdId(id: UUID, householdId: UUID): Boolean =
        springDataRepository.existsByIdAndHouseholdId(id, householdId)

    override fun deleteById(id: UUID) {
        springDataRepository.deleteById(id)
    }
}
