package org.tcc.api.domain.auth

import java.util.UUID

interface HouseholdRepository {
    fun save(household: Household): Household
    fun findById(id: UUID): Household?
}

interface UserRepository {
    fun save(user: AppUser): AppUser
    fun findById(id: UUID): AppUser?
    fun findByEmail(email: String): AppUser?
    fun existsByEmail(email: String): Boolean
    fun count(): Long
}

interface RefreshTokenRepository {
    fun save(refreshToken: RefreshToken): RefreshToken
    fun findByTokenHash(tokenHash: String): RefreshToken?
}
