package com.fabpulse.alarm.service;

import java.time.Duration;
import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("fabpulse.alarm")
public record AlarmProperties(
		@NotNull Duration offlineAfter,
		@NotNull Duration offlineCheckInterval,
		@NotNull Duration delayedAfter,
		@NotNull Duration flappingWindow,
		@Min(2) int flappingChanges,
		@NotNull Map<String, @Valid ControlLimit> controlLimits) {

	/** 蕭華特管制圖的界限：目標值加減 3 個標準差。 */
	public record ControlLimit(@NotBlank String label, double target, @Positive double sigma) {

		private static final int SIGMAS = 3;

		public double lower() {
			return target - SIGMAS * sigma;
		}

		public double upper() {
			return target + SIGMAS * sigma;
		}

		boolean isViolatedBy(double value) {
			return value < lower() || value > upper();
		}

	}

}
