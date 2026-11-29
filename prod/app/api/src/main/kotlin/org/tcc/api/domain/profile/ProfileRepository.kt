package org.tcc.api.domain.profile

import java.util.UUID

interface ProfileRepository {
    fun save(profile: Profile): Profile
    fun findById(id: UUID): Profile?
    fun findByIdAndHouseholdId(id: UUID, householdId: UUID): Profile?
    fun findSummaryById(id: UUID): ProfileSummary?
    fun findSummaryByIdAndHouseholdId(id: UUID, householdId: UUID): ProfileSummary?
    fun findAllSummaries(): List<ProfileSummary>
    fun findAllSummariesByHouseholdId(householdId: UUID): List<ProfileSummary>
    fun existsById(id: UUID): Boolean
    fun existsByIdAndHouseholdId(id: UUID, householdId: UUID): Boolean
    fun deleteById(id: UUID)
}
