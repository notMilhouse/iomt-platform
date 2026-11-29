package org.tcc.api.infrastructure.security

import org.tcc.api.domain.auth.UserRole
import java.util.UUID

data class AuthenticatedUser(
    val userId: UUID,
    val email: String,
    val role: UserRole,
    val householdId: UUID
)
