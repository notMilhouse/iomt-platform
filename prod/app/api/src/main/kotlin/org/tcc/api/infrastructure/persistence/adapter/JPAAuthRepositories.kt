package org.tcc.api.infrastructure.persistence.adapter

import org.springframework.stereotype.Component
import org.tcc.api.domain.auth.AppUser
import org.tcc.api.domain.auth.Household
import org.tcc.api.domain.auth.HouseholdRepository
import org.tcc.api.domain.auth.RefreshToken
import org.tcc.api.domain.auth.RefreshTokenRepository
import org.tcc.api.domain.auth.UserRepository
import org.tcc.api.infrastructure.persistence.entity.AppUserJPAEntity
import org.tcc.api.infrastructure.persistence.entity.HouseholdJPAEntity
import org.tcc.api.infrastructure.persistence.entity.RefreshTokenJPAEntity
import org.tcc.api.infrastructure.persistence.jpa.SpringDataHouseholdRepository
import org.tcc.api.infrastructure.persistence.jpa.SpringDataRefreshTokenRepository
import org.tcc.api.infrastructure.persistence.jpa.SpringDataUserRepository
import java.util.UUID

@Component
class JPAHouseholdRepository(
    private val springDataRepository: SpringDataHouseholdRepository
) : HouseholdRepository {
    override fun save(household: Household): Household =
        springDataRepository.save(HouseholdJPAEntity.fromDomain(household)).toDomain()

    override fun findById(id: UUID): Household? =
        springDataRepository.findById(id).map { it.toDomain() }.orElse(null)
}

@Component
class JPAUserRepository(
    private val springDataRepository: SpringDataUserRepository
) : UserRepository {
    override fun save(user: AppUser): AppUser =
        springDataRepository.save(AppUserJPAEntity.fromDomain(user)).toDomain()

    override fun findById(id: UUID): AppUser? =
        springDataRepository.findById(id).map { it.toDomain() }.orElse(null)

    override fun findByEmail(email: String): AppUser? =
        springDataRepository.findByEmail(email)?.toDomain()

    override fun existsByEmail(email: String): Boolean =
        springDataRepository.existsByEmail(email)

    override fun count(): Long =
        springDataRepository.count()
}

@Component
class JPARefreshTokenRepository(
    private val springDataRepository: SpringDataRefreshTokenRepository
) : RefreshTokenRepository {
    override fun save(refreshToken: RefreshToken): RefreshToken =
        springDataRepository.save(RefreshTokenJPAEntity.fromDomain(refreshToken)).toDomain()

    override fun findByTokenHash(tokenHash: String): RefreshToken? =
        springDataRepository.findByTokenHash(tokenHash)?.toDomain()
}
