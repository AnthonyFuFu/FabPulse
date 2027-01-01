package com.fabpulse.employee.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;

import com.fabpulse.employee.domain.Shift;
import com.fabpulse.employee.domain.Team;

import org.springframework.stereotype.Component;

/** 四班二輪：日班與夜班各兩組，每組做二休二。 */
@Component
public class ShiftSchedule {

	private static final int WORKING_DAYS = 2;

	private static final int CYCLE_DAYS = 4;

	private final ShiftProperties properties;

	public ShiftSchedule(ShiftProperties properties) {
		this.properties = properties;
	}

	public Shift at(Instant time) {
		ZonedDateTime local = time.atZone(properties.zone());
		if (local.toLocalTime().isBefore(properties.dayStart())) {
			// 夜班跨過午夜，凌晨屬於前一天開始的那一班
			return night(local.toLocalDate().minusDays(1));
		}
		if (local.toLocalTime().isBefore(properties.nightStart())) {
			return day(local.toLocalDate());
		}
		return night(local.toLocalDate());
	}

	private Shift day(LocalDate date) {
		return new Shift(isFirstTeam(date) ? Team.A : Team.B,
				date.atTime(properties.nightStart()).atZone(properties.zone()).toInstant());
	}

	private Shift night(LocalDate date) {
		return new Shift(isFirstTeam(date) ? Team.C : Team.D,
				date.plusDays(1).atTime(properties.dayStart()).atZone(properties.zone()).toInstant());
	}

	private boolean isFirstTeam(LocalDate date) {
		return Math.floorMod(ChronoUnit.DAYS.between(properties.rotationStart(), date), CYCLE_DAYS) < WORKING_DAYS;
	}

}
