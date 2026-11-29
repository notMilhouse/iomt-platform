package org.tcc.api.infrastructure.api

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.servlet.http.HttpServletRequest
import jakarta.validation.Valid
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseCookie
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.tcc.api.application.auth.AuthService
import org.tcc.api.application.auth.dto.AuthResponse
import org.tcc.api.application.auth.dto.LoginRequest
import org.tcc.api.application.auth.dto.RegisterRequest
import org.tcc.api.application.auth.dto.SseTicketResponse
import org.tcc.api.application.auth.dto.UserInfoResponse
import org.tcc.api.infrastructure.config.AuthProperties
import org.tcc.api.infrastructure.security.AuthenticatedUser
import org.tcc.api.infrastructure.security.SseTicketService
import java.time.Duration

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Authentication", description = "User registration, JWT session issuance, refresh token rotation, and SSE tickets")
class AuthController(
    private val authService: AuthService,
    private val sseTicketService: SseTicketService,
    private val authProperties: AuthProperties
) {

    @PostMapping("/register")
    @Operation(summary = "Register a new user account and issue access and refresh tokens")
    fun register(
        @Valid @RequestBody request: RegisterRequest,
        @AuthenticationPrincipal caller: AuthenticatedUser?
    ): ResponseEntity<AuthResponse> {
        val result = authService.register(request, caller)
        val cookie = buildRefreshCookie(result.refreshToken, Duration.ofSeconds(authProperties.refreshTokenTtlSeconds))
        return ResponseEntity.status(HttpStatus.CREATED)
            .header(HttpHeaders.SET_COOKIE, cookie.toString())
            .body(result.response)
    }

    @PostMapping("/login")
    @Operation(summary = "Authenticate with email and password")
    fun login(@Valid @RequestBody request: LoginRequest): ResponseEntity<AuthResponse> {
        val result = authService.login(request)
        val cookie = buildRefreshCookie(result.refreshToken, Duration.ofSeconds(authProperties.refreshTokenTtlSeconds))
        return ResponseEntity.ok()
            .header(HttpHeaders.SET_COOKIE, cookie.toString())
            .body(result.response)
    }

    @PostMapping("/refresh")
    @Operation(summary = "Rotate refresh token cookie and issue a fresh JWT access token")
    fun refresh(request: HttpServletRequest): ResponseEntity<AuthResponse> {
        val rawToken = extractRefreshCookie(request)
        val result = authService.refresh(rawToken)
        val cookie = buildRefreshCookie(result.refreshToken, Duration.ofSeconds(authProperties.refreshTokenTtlSeconds))
        return ResponseEntity.ok()
            .header(HttpHeaders.SET_COOKIE, cookie.toString())
            .body(result.response)
    }

    @PostMapping("/logout")
    @Operation(summary = "Revoke current refresh token and clear refresh cookie")
    fun logout(request: HttpServletRequest): ResponseEntity<Void> {
        val rawToken = extractRefreshCookie(request)
        authService.logout(rawToken)
        val clearCookie = buildRefreshCookie("", Duration.ZERO)
        return ResponseEntity.noContent()
            .header(HttpHeaders.SET_COOKIE, clearCookie.toString())
            .build()
    }

    @GetMapping("/me")
    @Operation(summary = "Return the currently authenticated user profile and household")
    fun me(@AuthenticationPrincipal user: AuthenticatedUser): ResponseEntity<UserInfoResponse> =
        ResponseEntity.ok(authService.currentUser(user))

    @PostMapping("/sse-ticket")
    @Operation(summary = "Issue a single-use short-lived ticket for authenticating an SSE connection")
    fun issueSseTicket(@AuthenticationPrincipal user: AuthenticatedUser): ResponseEntity<SseTicketResponse> {
        val (ticket, ttlSeconds) = sseTicketService.issueTicket(user)
        return ResponseEntity.ok(SseTicketResponse(ticket = ticket, expiresInSeconds = ttlSeconds))
    }

    private fun extractRefreshCookie(request: HttpServletRequest): String? =
        request.cookies?.firstOrNull { it.name == REFRESH_COOKIE_NAME }?.value

    private fun buildRefreshCookie(value: String, maxAge: Duration): ResponseCookie =
        ResponseCookie.from(REFRESH_COOKIE_NAME, value)
            .httpOnly(true)
            .secure(authProperties.cookieSecure)
            .sameSite("Lax")
            .path("/api/auth")
            .maxAge(maxAge)
            .build()

    companion object {
        const val REFRESH_COOKIE_NAME = "refresh_token"
    }
}
