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

    override fun findSummaryById(id: UUID): ProfileSummary? =
        springDataRepository.findSummaryById(id)?.toDomain()

    override fun findAllSummaries(): List<ProfileSummary> =
        springDataRepository.findAllSummaries().map { it.toDomain() }

    override fun existsById(id: UUID): Boolean =
        springDataRepository.existsById(id)

    override fun deleteById(id: UUID) {
        springDataRepository.deleteById(id)
    }
}
