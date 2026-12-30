package com.fabpulse.alarm.service;

import java.time.Duration;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("fabpulse.alarm")
public record AlarmProperties(
		@NotNull Duration offlineAfter,
		@NotNull Duration offlineCheckInterval,
		@NotNull Duration delayedAfter,
		@NotNull Duration flappingWindow,
		@Min(2) int flappingChanges) {

}
