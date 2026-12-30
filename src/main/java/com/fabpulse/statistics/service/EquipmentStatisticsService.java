package com.fabpulse.statistics.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.OptionalDouble;

import com.fabpulse.equipment.domain.EquipmentStatus;
import com.fabpulse.equipment.service.EquipmentService;
import com.fabpulse.loan.domain.LoanPurpose;
import com.fabpulse.statistics.dto.EquipmentMetricsResponse;
import com.fabpulse.statistics.dto.ReadingsResponse;
import com.fabpulse.statistics.dto.ReadingsResponse.Reading;
import com.fabpulse.statistics.dto.TimeRangeQuery;
import com.fabpulse.statistics.service.StatusTimeline.LoanPeriod;
import com.fabpulse.statistics.service.StatusTimeline.StatusPeriod;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 單一設備在一段時間內的統計；都是彙總查詢，直接寫 SQL。 */
@Service
@Transactional(readOnly = true)
public class EquipmentStatisticsService {

	/** 一張圖最多大約畫這麼多點。 */
	private static final long MAX_READINGS = 120;

	private static final long MIN_INTERVAL_SECONDS = 15;

	private final EquipmentService equipmentService;

	private final JdbcClient jdbc;

	private final Clock clock;

	public EquipmentStatisticsService(EquipmentService equipmentService, JdbcClient jdbc, Clock clock) {
		this.equipmentService = equipmentService;
		this.jdbc = jdbc;
		this.clock = clock;
	}

	public EquipmentMetricsResponse metrics(String equipmentCode, TimeRangeQuery query) {
		TimeRange range = TimeRange.of(query, clock.instant());
		Long equipmentId = equipmentService.require(equipmentCode).getId();
		StatusTimeline timeline = new StatusTimeline(range, findPeriods(equipmentId, range));
		return new EquipmentMetricsResponse(equipmentCode, range.from(), range.to(),
				timeline.secondsIn(EquipmentStatus.RUN), timeline.secondsIn(EquipmentStatus.IDLE),
				timeline.secondsIn(EquipmentStatus.DOWN), timeline.secondsIn(EquipmentStatus.UNKNOWN),
				timeline.changeCount(), timeline.downCount(), rounded(timeline.averageRecoverySeconds()),
				averageAcknowledgeSeconds(equipmentId, range), timeline.e10Times(findLoans(equipmentId, range)),
				timeline.segments());
	}

	public ReadingsResponse readings(String equipmentCode, TimeRangeQuery query) {
		TimeRange range = TimeRange.of(query, clock.instant());
		Long equipmentId = equipmentService.require(equipmentCode).getId();
		long interval = Math.max(MIN_INTERVAL_SECONDS, Math.ceilDiv(range.length().toSeconds(), MAX_READINGS));
		// 感測數值來自設備訊息，不是數字的內容略過
		List<Reading> readings = jdbc.sql("""
				SELECT date_bin(make_interval(secs => :interval), occurred_at, :from) AS time,
				       round(avg(CASE WHEN jsonb_typeof(payload_json #> '{data,temperature}') = 'number'
				                      THEN (payload_json #>> '{data,temperature}')::numeric END), 2) AS temperature,
				       round(avg(CASE WHEN jsonb_typeof(payload_json #> '{data,pressure}') = 'number'
				                      THEN (payload_json #>> '{data,pressure}')::numeric END), 2) AS pressure
				FROM equipment_event
				WHERE equipment_id = :equipmentId AND event_type = 'METRIC_REPORTED'
				  AND occurred_at >= :from AND occurred_at < :to
				GROUP BY 1
				ORDER BY 1
				""")
			.param("interval", interval)
			.param("equipmentId", equipmentId)
			.param("from", utc(range.from()))
			.param("to", utc(range.to()))
			.query((row, number) -> new Reading(instant(row, "time"), row.getBigDecimal("temperature"),
					row.getBigDecimal("pressure")))
			.list();
		return new ReadingsResponse(equipmentCode, range.from(), range.to(), interval, readings);
	}

	private List<StatusPeriod> findPeriods(Long equipmentId, TimeRange range) {
		return jdbc.sql("""
				SELECT new_status, started_at, ended_at
				FROM equipment_status_history
				WHERE equipment_id = :equipmentId AND started_at < :to AND (ended_at IS NULL OR ended_at > :from)
				ORDER BY started_at, id
				""")
			.param("equipmentId", equipmentId)
			.param("from", utc(range.from()))
			.param("to", utc(range.to()))
			.query((row, number) -> new StatusPeriod(EquipmentStatus.valueOf(row.getString("new_status")),
					instant(row, "started_at"), instant(row, "ended_at")))
			.list();
	}

	private List<LoanPeriod> findLoans(Long equipmentId, TimeRange range) {
		return jdbc.sql("""
				SELECT purpose, started_at, returned_at
				FROM equipment_loan
				WHERE equipment_id = :equipmentId AND started_at < :to AND (returned_at IS NULL OR returned_at > :from)
				""")
			.param("equipmentId", equipmentId)
			.param("from", utc(range.from()))
			.param("to", utc(range.to()))
			.query((row, number) -> new LoanPeriod(LoanPurpose.valueOf(row.getString("purpose")).isMaintenance(),
					instant(row, "started_at"), instant(row, "returned_at")))
			.list();
	}

	/** 範圍內建立的警報，從建立到有人確認的平均秒數；還沒確認的不列入。 */
	private Long averageAcknowledgeSeconds(Long equipmentId, TimeRange range) {
		return jdbc.sql("""
				SELECT round(avg(extract(epoch FROM greatest(acknowledged_at - opened_at, INTERVAL '0'))))::bigint AS seconds
				FROM alarm
				WHERE equipment_id = :equipmentId AND opened_at >= :from AND opened_at < :to AND acknowledged_at IS NOT NULL
				""")
			.param("equipmentId", equipmentId)
			.param("from", utc(range.from()))
			.param("to", utc(range.to()))
			.query((row, number) -> row.getObject("seconds", Long.class))
			.list()
			.getFirst();
	}

	private static Long rounded(OptionalDouble seconds) {
		return seconds.isPresent() ? Math.round(seconds.getAsDouble()) : null;
	}

	private static OffsetDateTime utc(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}

	private static Instant instant(ResultSet row, String column) throws SQLException {
		OffsetDateTime time = row.getObject(column, OffsetDateTime.class);
		return time == null ? null : time.toInstant();
	}

}
