package org.tcc.api.application.auth.dto

import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import org.tcc.api.domain.auth.AppUser
import org.tcc.api.domain.auth.Household
import org.tcc.api.domain.auth.UserRole
import java.util.UUID

data class RegisterRequest(
    @field:NotBlank(message = "Email is required.")
    @field:Email(message = "Email must be valid.")
    @field:Size(max = 255, message = "Email must not exceed 255 characters.")
    val email: String,

    @field:NotBlank(message = "Password is required.")
    @field:Size(min = 8, max = 128, message = "Password must be between 8 and 128 characters.")
    val password: String,

    @field:Size(max = 100, message = "Household name must not exceed 100 characters.")
    val householdName: String? = null
)

data class LoginRequest(
    @field:NotBlank(message = "Email is required.")
    @field:Email(message = "Email must be valid.")
    val email: String,

    @field:NotBlank(message = "Password is required.")
    val password: String
)

data class UserInfoResponse(
    val id: UUID,
    val email: String,
    val role: UserRole,
    val householdId: UUID,
    val householdName: String
) {
    companion object {
        fun from(user: AppUser, household: Household): UserInfoResponse = UserInfoResponse(
            id = user.id,
            email = user.email,
            role = user.role,
            householdId = user.householdId,
            householdName = household.name
        )
    }
}

data class AuthResponse(
    val accessToken: String,
    val expiresInSeconds: Long,
    val user: UserInfoResponse
)

data class AuthSessionResult(
    val response: AuthResponse,
    val refreshToken: String
)

data class SseTicketResponse(
    val ticket: String,
    val expiresInSeconds: Long
)
