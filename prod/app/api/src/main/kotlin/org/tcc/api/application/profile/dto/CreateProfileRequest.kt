package org.tcc.api.application.profile.dto

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

data class CreateProfileRequest(
    @field:NotBlank(message = "Profile name must not be blank.")
    @field:Size(max = 100, message = "Profile name must not exceed 100 characters.")
    val name: String
)
