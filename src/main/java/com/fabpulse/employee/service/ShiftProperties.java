package com.fabpulse.employee.service;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("fabpulse.shift")
public record ShiftProperties(@NotNull ZoneId zone, @NotNull LocalTime dayStart, @NotNull LocalTime nightStart,
		@NotNull LocalDate rotationStart) {

}
