package org.tcc.api.infrastructure.persistence.jpa

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository
import org.tcc.api.infrastructure.persistence.entity.AppUserJPAEntity
import org.tcc.api.infrastructure.persistence.entity.HouseholdJPAEntity
import org.tcc.api.infrastructure.persistence.entity.RefreshTokenJPAEntity
import java.util.UUID

@Repository
interface SpringDataHouseholdRepository : JpaRepository<HouseholdJPAEntity, UUID>

@Repository
interface SpringDataUserRepository : JpaRepository<AppUserJPAEntity, UUID> {
    fun findByEmail(email: String): AppUserJPAEntity?
    fun existsByEmail(email: String): Boolean
}

@Repository
interface SpringDataRefreshTokenRepository : JpaRepository<RefreshTokenJPAEntity, UUID> {
    fun findByTokenHash(tokenHash: String): RefreshTokenJPAEntity?
}
