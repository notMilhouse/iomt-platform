package org.tcc.api.infrastructure.persistence.adapter

import org.springframework.stereotype.Component
import org.tcc.api.domain.profile.Profile
import org.tcc.api.domain.profile.ProfileRepository
import org.tcc.api.infrastructure.persistence.entity.ProfileJPAEntity
import org.tcc.api.infrastructure.persistence.jpa.SpringDataProfileRepository
import java.util.UUID

@Component
class JPAProfileRepository(
    private val springDataRepository: SpringDataProfileRepository
) : ProfileRepository {

    override fun save(profile: Profile): Profile {
        val entity = ProfileJPAEntity(
            id = null,
            name = profile.name
        )
        val savedEntity = springDataRepository.save(entity)
        return savedEntity.toDomain()
    }

    override fun update(profile: Profile): Profile {
        val existing = springDataRepository.findById(profile.id)
            .orElseThrow { NoSuchElementException("Profile not found with id: ${profile.id}") }
        existing.name = profile.name
        val savedEntity = springDataRepository.save(existing)
        return savedEntity.toDomain()
    }

    override fun findById(id: UUID): Profile? {
        return springDataRepository.findById(id)
            .map { it.toDomain() }
            .orElse(null)
    }

    override fun findByName(name: String): Profile? {
        return springDataRepository.findByName(name)?.toDomain()
    }

    override fun findAll(): List<Profile> {
        return springDataRepository.findAll().map { it.toDomain() }
    }

    override fun deleteById(id: UUID): Boolean {
        return if (springDataRepository.existsById(id)) {
            springDataRepository.deleteById(id)
            true
        } else {
            false
        }
    }

    private fun ProfileJPAEntity.toDomain() = Profile(
        id = requireNotNull(this.id) { "Persisted profile entity has null id" },
        name = this.name
    )
}
