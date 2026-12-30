package com.fabpulse.event.service;

import java.time.Duration;

import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("fabpulse.event")
public record EventProperties(@NotNull Duration maxClockSkew, @NotNull Duration retention) {

}
