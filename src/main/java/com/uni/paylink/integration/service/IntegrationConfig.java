package com.uni.paylink.integration.service;

import java.net.http.HttpClient;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/** One bean per biller adapter (Adapter pattern), all built from BillerProperties. */
@Configuration
@EnableConfigurationProperties(BillerProperties.class)
public class IntegrationConfig {

    @Bean
    HttpClient billerHttpClient(BillerProperties properties) {
        return HttpClient.newBuilder().connectTimeout(properties.timeout()).build();
    }

    @Bean
    ElectroCoAdapter electroCoAdapter(HttpClient billerHttpClient, JsonMapper json, BillerProperties p,
            Clock clock) {
        return new ElectroCoAdapter(billerHttpClient, json, p.electroco().url(), p.timeout(),
                p.electroco().secret(), clock);
    }

    @Bean
    AquaCoAdapter aquaCoAdapter(HttpClient billerHttpClient, BillerProperties p) {
        return new AquaCoAdapter(billerHttpClient, p.aquaco().url(), p.timeout());
    }

    @Bean
    TopUpNetAdapter topUpNetAdapter(HttpClient billerHttpClient, JsonMapper json, BillerProperties p) {
        return new TopUpNetAdapter(billerHttpClient, json, p.topupnet().url(), p.timeout(), p.topupnet().callbackUrl());
    }
}
