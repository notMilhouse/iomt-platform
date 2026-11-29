package org.tcc.api.infrastructure.config

import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class OpenApiConfig {

    @Bean
    fun hubServiceOpenApi(): OpenAPI = OpenAPI()
        .info(
            Info()
                .title("Smart Scale HubService API")
                .version("1.0.0")
                .description(
                    "REST and Server-Sent Events API for user profiles, facial embedding enrollment, " +
                        "pgvector biometric matching, and weight measurement tracking."
                )
        )
}
