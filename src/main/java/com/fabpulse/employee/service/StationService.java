package com.fabpulse.employee.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.fabpulse.employee.domain.Shift;
import com.fabpulse.employee.domain.Team;
import com.fabpulse.employee.dto.StationsResponse;
import com.fabpulse.employee.dto.StationsResponse.Contact;
import com.fabpulse.employee.dto.StationsResponse.Station;
import com.fabpulse.employee.dto.StationsResponse.Step;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 每一站的負責人、輪班作業員與聯絡方式。 */
@Service
public class StationService {

	private final JdbcClient jdbc;

	private final ShiftSchedule schedule;

	private final Clock clock;

	public StationService(JdbcClient jdbc, ShiftSchedule schedule, Clock clock) {
		this.jdbc = jdbc;
		this.schedule = schedule;
		this.clock = clock;
	}

	/** 站點依製程順序排列；同一站先列負責人，再依組別。 */
	@Transactional(readOnly = true)
	public StationsResponse stations() {
		Shift shift = schedule.at(clock.instant());
		Map<String, List<String>> equipment = byStation("""
				SELECT split_part(equipment_code, '-', 1) AS station, equipment_code FROM equipment ORDER BY equipment_code
				""", (row, number) -> row.getString("equipment_code"));
		Map<String, List<Step>> steps = byStation("""
				SELECT equipment_group AS station, step_no, name FROM process_step ORDER BY step_no
				""", (row, number) -> new Step(row.getInt("step_no"), row.getString("name")));
		Map<String, List<Contact>> contacts = byStation("""
				SELECT o.equipment_group AS station, o.is_lead, e.* FROM station_owner o
				JOIN employee e ON e.code = o.employee_code
				ORDER BY o.is_lead DESC, e.team NULLS FIRST, e.code
				""", (row, number) -> toContact(row, shift));

		List<Station> stations = jdbc.sql("""
				SELECT g.code, g.name, d.name AS department FROM equipment_group g
				JOIN department d ON d.code = g.department_code
				ORDER BY (SELECT min(p.step_no) FROM process_step p WHERE p.equipment_group = g.code) NULLS LAST, g.code
				""").query((row, number) -> {
			String code = row.getString("code");
			return new Station(code, row.getString("name"), row.getString("department"),
					equipment.getOrDefault(code, List.of()), steps.getOrDefault(code, List.of()),
					contacts.getOrDefault(code, List.of()));
		}).list();
		return new StationsResponse(shift, stations);
	}

	private <T> Map<String, List<T>> byStation(String sql, RowMapper<T> mapper) {
		return jdbc.sql(sql)
			.query((row, number) -> Map.entry(row.getString("station"), mapper.mapRow(row, number)))
			.list()
			.stream()
			.collect(Collectors.groupingBy(Map.Entry::getKey,
					Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
	}

	private static Contact toContact(ResultSet row, Shift shift) throws SQLException {
		String code = row.getString("team");
		Team team = code == null ? null : Team.valueOf(code);
		return new Contact(row.getString("code"), row.getString("name"), row.getString("title"), team,
				row.getString("extension"), row.getString("email"), row.getBoolean("is_lead"), team == shift.team());
	}

}
