package com.fabpulse.statistics.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import com.fabpulse.equipment.domain.EquipmentStatus;
import com.fabpulse.statistics.dto.MonitoringQuery;
import com.fabpulse.statistics.dto.MonitoringResponse;
import com.fabpulse.statistics.dto.MonitoringResponse.EquipmentTimeline;
import com.fabpulse.statistics.dto.MonitoringResponse.Interval;
import com.fabpulse.statistics.service.StatusTimeline.StatusPeriod;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 全廠設備與生產的變化；程式本身的狀況（回應時間、記憶體）由 Grafana 監控，不在這裡。 */
@Service
@Transactional(readOnly = true)
public class MonitoringService {

	private static final int MAX_INTERVALS = 30;

	private final JdbcClient jdbc;

	private final Clock clock;

	public MonitoringService(JdbcClient jdbc, Clock clock) {
		this.jdbc = jdbc;
		this.clock = clock;
	}

	public MonitoringResponse summary(MonitoringQuery query) {
		Instant to = clock.instant();
		Duration length = Duration.ofHours(query.hours());
		long interval = intervalSeconds(length);
		// 對齊整數的時間，重新整理時每一段的內容才不會改變
		Instant from = Instant.ofEpochSecond(Math.floorDiv(to.minus(length).getEpochSecond(), interval) * interval);
		TimeRange range = new TimeRange(from, to);
		return new MonitoringResponse(from, to, interval, equipment(range), intervals(range, interval));
	}

	private static long intervalSeconds(Duration length) {
		return Stream.of(2, 5, 10, 15, 30, 60)
			.map(minutes -> Duration.ofMinutes(minutes).toSeconds())
			.filter(seconds -> length.toSeconds() / seconds <= MAX_INTERVALS)
			.findFirst()
			.orElseThrow();
	}

	private List<EquipmentTimeline> equipment(TimeRange range) {
		Map<String, List<StatusPeriod>> periods = new LinkedHashMap<>();
		jdbc.sql("""
				SELECT e.equipment_code, h.new_status, h.started_at, h.ended_at
				FROM equipment e
				LEFT JOIN equipment_status_history h ON h.equipment_id = e.id AND h.started_at < :to
				                                        AND (h.ended_at IS NULL OR h.ended_at > :from)
				ORDER BY e.line_id, e.equipment_code, h.started_at, h.id
				""").params(params(range)).query(row -> {
			List<StatusPeriod> found = periods.computeIfAbsent(row.getString("equipment_code"), code -> new ArrayList<>());
			if (row.getString("new_status") != null) {
				found.add(new StatusPeriod(EquipmentStatus.valueOf(row.getString("new_status")),
						instant(row, "started_at"), instant(row, "ended_at")));
			}
		});
		return periods.entrySet()
			.stream()
			.map(entry -> new EquipmentTimeline(entry.getKey(), new StatusTimeline(range, entry.getValue()).segments()))
			.toList();
	}

	private List<Interval> intervals(TimeRange range, long interval) {
		return jdbc.sql("""
				WITH happened AS (
				    SELECT 'STEP' AS kind, ended_at AS time FROM lot_step WHERE ended_at >= :from AND ended_at < :to
				    UNION ALL
				    SELECT 'LOT', completed_at FROM lot WHERE completed_at >= :from AND completed_at < :to
				    UNION ALL
				    SELECT 'HOLD', held_at FROM lot WHERE held_at >= :from AND held_at < :to
				    UNION ALL
				    SELECT 'HOLD', held_at FROM lot_rework WHERE held_at >= :from AND held_at < :to
				    UNION ALL
				    SELECT 'ALARM', opened_at FROM alarm WHERE opened_at >= :from AND opened_at < :to
				)
				SELECT t.time, count(*) FILTER (WHERE h.kind = 'STEP') AS steps,
				       count(*) FILTER (WHERE h.kind = 'LOT') AS lots,
				       count(*) FILTER (WHERE h.kind = 'HOLD') AS holds,
				       count(*) FILTER (WHERE h.kind = 'ALARM') AS alarms
				FROM generate_series(CAST(:from AS timestamptz), :to, make_interval(secs => :interval)) AS t(time)
				LEFT JOIN happened h ON h.time >= t.time AND h.time < t.time + make_interval(secs => :interval)
				GROUP BY t.time
				ORDER BY t.time
				""")
			.params(params(range))
			.param("interval", interval)
			.query((row, number) -> new Interval(instant(row, "time"), row.getLong("steps"), row.getLong("lots"),
					row.getLong("holds"), row.getLong("alarms")))
			.list();
	}

	private static Map<String, Object> params(TimeRange range) {
		return Map.of("from", range.from().atOffset(ZoneOffset.UTC), "to", range.to().atOffset(ZoneOffset.UTC));
	}

	private static Instant instant(ResultSet row, String column) throws SQLException {
		OffsetDateTime time = row.getObject(column, OffsetDateTime.class);
		return time == null ? null : time.toInstant();
	}

}
