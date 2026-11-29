package org.tcc.api.domain.profile

import java.util.UUID

interface ProfileRepository {
    fun save(profile: Profile): Profile
    fun findById(id: UUID): Profile?
    fun findSummaryById(id: UUID): ProfileSummary?
    fun findAllSummaries(): List<ProfileSummary>
    fun existsById(id: UUID): Boolean
    fun deleteById(id: UUID)
}
