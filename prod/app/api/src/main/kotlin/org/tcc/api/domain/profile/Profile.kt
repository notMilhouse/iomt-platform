package org.tcc.api.domain.profile

import org.tcc.api.domain.auth.Household
import java.time.Instant
import java.util.UUID

data class Profile(
    val id: UUID,
    val name: String,
    val createdAt: Instant,
    val updatedAt: Instant,
    val householdId: UUID = Household.DEFAULT_HOUSEHOLD_ID
) {
    init {
        validateName(name)
        require(name == name.trim()) { "Profile name must not have leading or trailing whitespace." }
    }

    fun rename(rawName: String, now: Instant = Instant.now()): Profile {
        val normalized = normalizeName(rawName)
        return copy(name = normalized, updatedAt = now)
    }

    companion object {
        const val MAX_NAME_LENGTH = 100

        fun create(
            rawName: String,
            now: Instant = Instant.now(),
            householdId: UUID = Household.DEFAULT_HOUSEHOLD_ID
        ): Profile {
            val normalized = normalizeName(rawName)
            return Profile(
                id = UUID.randomUUID(),
                name = normalized,
                createdAt = now,
                updatedAt = now,
                householdId = householdId
            )
        }

        private fun normalizeName(rawName: String): String {
            val trimmed = rawName.trim()
            validateName(trimmed)
            return trimmed
        }

        private fun validateName(value: String) {
            require(value.isNotBlank()) { "Profile name must not be blank." }
            require(value.length <= MAX_NAME_LENGTH) {
                "Profile name must not exceed $MAX_NAME_LENGTH characters."
            }
        }
    }
}

data class ProfileSummary(
    val profile: Profile,
    val embeddingCount: Long,
    val measurementCount: Long
)
