package org.tcc.api.infrastructure.security

import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ProblemDetail
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.CorsConfigurationSource
import org.springframework.web.cors.UrlBasedCorsConfigurationSource
import org.tcc.api.infrastructure.config.AuthProperties
import org.tcc.api.infrastructure.config.CorsProperties
import java.net.URI

@Configuration
@EnableWebSecurity
class SecurityConfig(
    private val jwtAuthenticationFilter: JwtAuthenticationFilter,
    private val corsProperties: CorsProperties,
    private val authProperties: AuthProperties,
    private val objectMapper: ObjectMapper
) {

    @Bean
    fun passwordEncoder(): PasswordEncoder = BCryptPasswordEncoder(authProperties.bcryptStrength)

    @Bean
    fun corsConfigurationSource(): CorsConfigurationSource {
        val origins = corsProperties.allowedOrigins
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val config = CorsConfiguration().apply {
            allowedOrigins = origins
            allowedMethods = listOf("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS")
            allowedHeaders = listOf("*")
            allowCredentials = true
            maxAge = 3600L
        }

        return UrlBasedCorsConfigurationSource().apply {
            registerCorsConfiguration("/api/**", config)
            registerCorsConfiguration("/actuator/**", config)
        }
    }

    @Bean
    fun securityFilterChain(http: HttpSecurity): SecurityFilterChain {
        http
            .csrf { it.disable() }
            .cors { it.configurationSource(corsConfigurationSource()) }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .exceptionHandling { ex ->
                ex.authenticationEntryPoint { _, response, _ ->
                    val detail = ProblemDetail.forStatusAndDetail(
                        HttpStatus.UNAUTHORIZED,
                        "Authentication is required to access this resource."
                    ).apply {
                        title = "Unauthorized"
                        type = URI.create("urn:smartscale:error:unauthorized")
                    }
                    response.status = HttpStatus.UNAUTHORIZED.value()
                    response.contentType = MediaType.APPLICATION_PROBLEM_JSON_VALUE
                    objectMapper.writeValue(response.outputStream, detail)
                }
                ex.accessDeniedHandler { _, response, _ ->
                    val detail = ProblemDetail.forStatusAndDetail(
                        HttpStatus.FORBIDDEN,
                        "Insufficient permissions to perform this action."
                    ).apply {
                        title = "Forbidden"
                        type = URI.create("urn:smartscale:error:forbidden")
                    }
                    response.status = HttpStatus.FORBIDDEN.value()
                    response.contentType = MediaType.APPLICATION_PROBLEM_JSON_VALUE
                    objectMapper.writeValue(response.outputStream, detail)
                }
            }
            .authorizeHttpRequests { auth ->
                auth
                    .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                    .requestMatchers(
                        "/api/auth/register",
                        "/api/auth/login",
                        "/api/auth/refresh",
                        "/api/events/stream",
                        "/actuator/health",
                        "/actuator/health/**",
                        "/actuator/info",
                        "/actuator/prometheus",
                        "/swagger-ui/**",
                        "/swagger-ui.html",
                        "/v3/api-docs/**"
                    ).permitAll()
                    .requestMatchers(HttpMethod.PUT, "/api/devices/**").hasRole("ADMIN")
                    .requestMatchers(HttpMethod.GET, "/api/devices/**", "/api/clusters/**").hasAnyRole("MEMBER", "ADMIN")
                    .requestMatchers("/api/auth/me", "/api/auth/logout", "/api/auth/sse-ticket").authenticated()
                    .requestMatchers(
                        "/api/profiles/**",
                        "/api/embeddings/**",
                        "/api/measurements/**",
                        "/api/metrics/**"
                    ).hasAnyRole("MEMBER", "ADMIN")
                    .anyRequest().authenticated()
            }
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter::class.java)

        return http.build()
    }
}
