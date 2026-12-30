package com.fabpulse.statistics.service;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import com.fabpulse.alarm.service.AlarmProperties;
import com.fabpulse.equipment.domain.EquipmentStatus;
import com.fabpulse.event.domain.RejectionReason;
import com.fabpulse.statistics.dto.DashboardResponse;
import com.fabpulse.statistics.dto.DashboardResponse.MessageQuality;
import com.fabpulse.statistics.dto.DashboardResponse.Rejection;
import com.fabpulse.statistics.dto.DashboardResponse.StatusChange;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 總覽頁需要的摘要，一次請求全部取得。 */
@Service
@Transactional(readOnly = true)
public class DashboardService {

	private static final Duration MESSAGE_WINDOW = Duration.ofHours(1);

	private static final int RECENT_CHANGES = 8;

	private static final int RECENT_REJECTIONS = 5;

	private final JdbcClient jdbc;

	private final AlarmProperties alarmProperties;

	private final Clock clock;

	public DashboardService(JdbcClient jdbc, AlarmProperties alarmProperties, Clock clock) {
		this.jdbc = jdbc;
		this.alarmProperties = alarmProperties;
		this.clock = clock;
	}

	public DashboardResponse summary() {
		Map<EquipmentStatus, Long> statusCounts = statusCounts();
		long total = statusCounts.values().stream().mapToLong(Long::longValue).sum();
		return new DashboardResponse(total, statusCounts, countAlarms("OPEN"), countAlarms("ACKNOWLEDGED"),
				countLots("WAITING", "PROCESSING"), countLots("HOLD"), recentStatusChanges(), messageQuality());
	}

	private Map<EquipmentStatus, Long> statusCounts() {
		Map<EquipmentStatus, Long> counts = new EnumMap<>(EquipmentStatus.class);
		for (EquipmentStatus status : EquipmentStatus.values()) {
			counts.put(status, 0L);
		}
		jdbc.sql("SELECT current_status, count(*) AS total FROM equipment GROUP BY current_status")
			.query(row -> {
				counts.put(EquipmentStatus.valueOf(row.getString("current_status")), row.getLong("total"));
			});
		return counts;
	}

	private long countAlarms(String status) {
		return jdbc.sql("SELECT count(*) FROM alarm WHERE status = :status")
			.param("status", status)
			.query(Long.class)
			.single();
	}

	private long countLots(String... statuses) {
		return jdbc.sql("SELECT count(*) FROM lot WHERE status IN (:statuses)")
			.param("statuses", List.of(statuses))
			.query(Long.class)
			.single();
	}

	private List<StatusChange> recentStatusChanges() {
		return jdbc.sql("""
				SELECT e.equipment_code, h.previous_status, h.new_status, h.started_at
				FROM equipment_status_history h JOIN equipment e ON e.id = h.equipment_id
				ORDER BY h.started_at DESC, h.id DESC
				LIMIT :limit
				""")
			.param("limit", RECENT_CHANGES)
			.query((row, number) -> new StatusChange(row.getString("equipment_code"),
					EquipmentStatus.valueOf(row.getString("previous_status")),
					EquipmentStatus.valueOf(row.getString("new_status")),
					row.getObject("started_at", OffsetDateTime.class).toInstant()))
			.list();
	}

	private MessageQuality messageQuality() {
		OffsetDateTime since = clock.instant().minus(MESSAGE_WINDOW).atOffset(ZoneOffset.UTC);
		return jdbc.sql("""
				SELECT count(*) AS stored,
				       count(*) FILTER (WHERE received_at - occurred_at > make_interval(secs => :delayedAfter)) AS delayed,
				       (SELECT count(*) FROM rejected_message WHERE received_at >= :since) AS rejected
				FROM equipment_event
				WHERE received_at >= :since
				""")
			.param("delayedAfter", alarmProperties.delayedAfter().toSeconds())
			.param("since", since)
			.query((row, number) -> new MessageQuality(since.toInstant(), row.getLong("stored"), row.getLong("delayed"),
					row.getLong("rejected"), recentRejections(since)))
			.single();
	}

	private List<Rejection> recentRejections(OffsetDateTime since) {
		return jdbc.sql("""
				SELECT received_at, reason, topic FROM rejected_message
				WHERE received_at >= :since
				ORDER BY received_at DESC, id DESC
				LIMIT :limit
				""")
			.param("since", since)
			.param("limit", RECENT_REJECTIONS)
			.query((row, number) -> new Rejection(row.getObject("received_at", OffsetDateTime.class).toInstant(),
					RejectionReason.valueOf(row.getString("reason")), row.getString("topic")))
			.list();
	}

}
