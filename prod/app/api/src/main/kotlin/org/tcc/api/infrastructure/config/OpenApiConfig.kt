package org.tcc.api.infrastructure.config

import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.security.SecurityRequirement
import io.swagger.v3.oas.models.security.SecurityScheme
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class OpenApiConfig {

    @Bean
    fun hubServiceOpenApi(): OpenAPI {
        val bearerSchemeName = "bearerAuth"
        return OpenAPI()
            .info(
                Info()
                    .title("Smart Scale HubService API")
                    .version("2.0.0")
                    .description(
                        "Authenticated REST and Server-Sent Events API for household profiles, biometric enrollment, " +
                            "IoMT device registry, unassigned weigh-in review, and multi-metric health telemetry."
                    )
            )
            .addSecurityItem(SecurityRequirement().addList(bearerSchemeName))
            .components(
                Components().addSecuritySchemes(
                    bearerSchemeName,
                    SecurityScheme()
                        .name(bearerSchemeName)
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                )
            )
    }
}
