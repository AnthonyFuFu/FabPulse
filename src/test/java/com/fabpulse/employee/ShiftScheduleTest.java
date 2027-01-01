package com.fabpulse.employee;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;

import com.fabpulse.employee.domain.Shift;
import com.fabpulse.employee.domain.Team;
import com.fabpulse.employee.service.ShiftProperties;
import com.fabpulse.employee.service.ShiftSchedule;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ShiftScheduleTest {

	private final ShiftSchedule schedule = new ShiftSchedule(new ShiftProperties(ZoneId.of("Asia/Taipei"),
			LocalTime.of(7, 0), LocalTime.of(19, 0), LocalDate.of(2026, 1, 1)));

	@ParameterizedTest
	@CsvSource({
			// 兩天 A、C 組，兩天 B、D 組
			"2026-01-01T07:00, A, 2026-01-01T19:00", "2026-01-02T18:59, A, 2026-01-02T19:00",
			"2026-01-02T19:00, C, 2026-01-03T07:00", "2026-01-03T12:00, B, 2026-01-03T19:00",
			"2026-01-04T23:00, D, 2026-01-05T07:00", "2026-01-05T12:00, A, 2026-01-05T19:00",
			// 凌晨仍是前一天的夜班
			"2026-01-03T06:59, C, 2026-01-03T07:00", "2026-01-05T00:00, D, 2026-01-05T07:00",
			// 輪班起始日之前也能推算
			"2025-12-31T12:00, B, 2025-12-31T19:00" })
	void findsTeamOnDuty(String local, Team team, String endsAt) {
		assertThat(schedule.at(taipei(local))).isEqualTo(new Shift(team, taipei(endsAt)));
	}

	private static Instant taipei(String local) {
		return OffsetDateTime.parse(local + ":00+08:00").toInstant();
	}

}
