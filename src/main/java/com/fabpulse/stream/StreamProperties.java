package com.fabpulse.stream;

import java.time.Duration;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("fabpulse.stream")
public record StreamProperties(@NotNull Duration heartbeat, @Min(1) int maxConnections) {

}
