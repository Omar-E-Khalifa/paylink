package com.uni.paylink.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI specification metadata and JWT Bearer security scheme for Swagger UI (TECH-03).
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI paylinkOpenApi() {
        SecurityScheme bearerScheme = new SecurityScheme()
                .name(SecurityConfig.BEARER_SCHEME_NAME)
                .type(SecurityScheme.Type.HTTP)
                .scheme("bearer")
                .bearerFormat("JWT")
                .description("Paste a signed PayLink JWT access token (without the 'Bearer ' prefix).");

        return new OpenAPI()
                .info(new Info()
                        .title("PayLink API")
                        .version("v1")
                        .description("PayLink modular monolith bill-payment and wallet API"))
                .components(new Components()
                        .addSecuritySchemes(SecurityConfig.BEARER_SCHEME_NAME, bearerScheme))
                .addSecurityItem(new SecurityRequirement()
                        .addList(SecurityConfig.BEARER_SCHEME_NAME));
    }
}
