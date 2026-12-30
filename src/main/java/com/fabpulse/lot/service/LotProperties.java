package com.fabpulse.lot.service;

import java.time.Duration;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("fabpulse.lot")
public record LotProperties(@NotNull Duration checkInterval, @NotNull Duration grace, @NotNull Duration stalledAfter,
		@Min(1) int maxReleased) {

}
