package org.tcc.api.domain.profile

import java.util.UUID

data class Profile(
    val id: UUID = UUID.randomUUID(),
    val name: String
) {
    init {
        require(name.isNotBlank()) { "Profile name cannot be blank" }
        require(name.length <= 100) { "Profile name cannot exceed 100 characters" }
    }

    fun updateDetails(name: String): Profile {
        val trimmed = name.trim()
        return copy(name = trimmed)
    }
}
