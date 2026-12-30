package com.fabpulse.statistics.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.fabpulse.statistics.dto.TimeRangeQuery;
import com.fabpulse.statistics.dto.WipResponse;
import com.fabpulse.statistics.dto.WipResponse.Group;
import com.fabpulse.statistics.dto.WipResponse.Release;
import com.fabpulse.statistics.dto.WipResponse.TrendPoint;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 在製品的統計與投片建議；做法依據 docs/references.md 的 WIP 文獻。
 *
 * <p>
 * 批次從第一步開始加工算起，到完成或判定為止都是在製品，扣留中的也算。
 */
@Service
@Transactional(readOnly = true)
public class WipService {

	private static final int TREND_POINTS = 48;

	/** 批次離開產線的時間；還在產線上時是 NULL。 */
	private static final String LEFT_AT = "coalesce(l.completed_at, l.disposed_at)";

	private final JdbcClient jdbc;

	private final WipProperties properties;

	private final Clock clock;

	public WipService(JdbcClient jdbc, WipProperties properties, Clock clock) {
		this.jdbc = jdbc;
		this.properties = properties;
		this.clock = clock;
	}

	public WipResponse summary(TimeRangeQuery query) {
		TimeRange range = TimeRange.of(query, clock.instant());
		Map<String, Object> params = Map.of("from", range.from().atOffset(ZoneOffset.UTC), "to",
				range.to().atOffset(ZoneOffset.UTC));
		long rangeSeconds = range.length().toSeconds();
		List<Group> groups = groups(params, rangeSeconds);
		double averageWip = averageWip(params, rangeSeconds);
		Completed completed = completed(params);
		Long littleCycle = completed.lots() == 0 ? null : Math.round(averageWip * rangeSeconds / completed.lots());
		return new WipResponse(range.from(), range.to(), groups.stream().mapToLong(Group::waiting).sum(),
				groups.stream().mapToLong(Group::processing).sum(), groups.stream().mapToLong(Group::onHold).sum(),
				averageWip, completed.lots(), completed.cycleSeconds(), completed.processSeconds(), littleCycle,
				release(groups), groups, trend(params, rangeSeconds));
	}

	/** 每種設備前面的批次，以及這段時間加工批次的時間比例。 */
	private List<Group> groups(Map<String, Object> params, long rangeSeconds) {
		return jdbc.sql("""
				SELECT g.code, g.name, tool.total, tool.available, tool.busy_seconds,
				       wip.waiting, wip.processing, wip.on_hold
				FROM equipment_group g
				CROSS JOIN LATERAL (
				    SELECT count(*) AS total,
				           count(*) FILTER (WHERE e.current_status IN ('RUN', 'IDLE') AND NOT EXISTS (
				               SELECT 1 FROM equipment_loan b
				               WHERE b.equipment_id = e.id AND b.status IN ('IN_USE', 'QUALIFYING'))) AS available,
				           coalesce(sum((
				               -- 爐管一次加工好幾批，重疊的時間只算一次
				               SELECT sum(extract(epoch FROM upper(busy) - lower(busy)))
				               FROM (SELECT unnest(range_agg(tstzrange(greatest(s.started_at, :from),
				                                                       least(coalesce(s.ended_at, l.held_at, :to), :to)))) AS busy
				                     FROM lot_step s JOIN lot l ON l.id = s.lot_id
				                     WHERE s.equipment_id = e.id AND s.started_at < :to
				                       AND coalesce(s.ended_at, l.held_at, :to) > greatest(s.started_at, :from)) b)), 0) AS busy_seconds
				    FROM equipment e WHERE split_part(e.equipment_code, '-', 1) = g.code
				) tool
				CROSS JOIN LATERAL (
				    SELECT count(*) FILTER (WHERE l.status = 'WAITING') AS waiting,
				           count(*) FILTER (WHERE l.status = 'PROCESSING') AS processing,
				           count(*) FILTER (WHERE l.status = 'HOLD') AS on_hold
				    FROM lot l JOIN process_step p ON p.step_no = l.current_step_no
				    WHERE p.equipment_group = g.code
				) wip
				ORDER BY (SELECT min(p.step_no) FROM process_step p WHERE p.equipment_group = g.code)
				""")
			.params(params)
			.query((row, number) -> new Group(row.getString("code"), row.getString("name"), row.getLong("total"),
					row.getLong("available"), row.getLong("waiting"), row.getLong("processing"), row.getLong("on_hold"),
					row.getLong("total") == 0 ? 0
							: row.getDouble("busy_seconds") / (row.getLong("total") * rangeSeconds)))
			.list();
	}

	/** 利用率最高的設備種類視為瓶頸；瓶頸負荷過高或全部不能生產時，繼續投片只會增加在製量。 */
	private Release release(List<Group> groups) {
		int limit = properties.bottleneckLimit();
		Optional<Group> found = groups.stream()
			.filter(group -> group.utilization() > 0)
			.max(Comparator.comparingDouble(Group::utilization));
		if (found.isEmpty()) {
			return new Release(true, null, 0, limit, "這段時間沒有加工紀錄，還無法判斷瓶頸站。");
		}
		Group bottleneck = found.get();
		long wip = bottleneck.active();
		if (bottleneck.available() == 0) {
			return new Release(false, bottleneck.name(), wip, limit,
					"瓶頸站「%s」目前沒有可以生產的設備，恢復之前不要投片。".formatted(bottleneck.name()));
		}
		if (wip > limit) {
			return new Release(false, bottleneck.name(), wip, limit,
					"瓶頸站「%s」有 %d 批，超過上限 %d 批，降下來之前不要投片。".formatted(bottleneck.name(), wip, limit));
		}
		return new Release(true, bottleneck.name(), wip, limit,
				"瓶頸站「%s」有 %d 批，沒有超過上限 %d 批。".formatted(bottleneck.name(), wip, limit));
	}

	private double averageWip(Map<String, Object> params, long rangeSeconds) {
		double lotSeconds = jdbc.sql("""
				SELECT coalesce(sum(extract(epoch FROM least(coalesce(%1$s, :to), :to) - greatest(l.started_at, :from))), 0)
				FROM lot l WHERE l.started_at < :to AND coalesce(%1$s, :to) > :from
				""".formatted(LEFT_AT)).params(params).query(Double.class).single();
		return lotSeconds / rangeSeconds;
	}

	private Completed completed(Map<String, Object> params) {
		return jdbc.sql("""
				SELECT count(*) AS lots, avg(extract(epoch FROM l.completed_at - l.started_at))::bigint AS cycle_seconds,
				       avg((SELECT sum(extract(epoch FROM s.ended_at - s.started_at)) FROM lot_step s
				            WHERE s.lot_id = l.id))::bigint AS process_seconds
				FROM lot l WHERE l.completed_at >= :from AND l.completed_at < :to
				""")
			.params(params)
			.query((row, number) -> new Completed(row.getLong("lots"), row.getObject("cycle_seconds", Long.class),
					row.getObject("process_seconds", Long.class)))
			.single();
	}

	private List<TrendPoint> trend(Map<String, Object> params, long rangeSeconds) {
		return jdbc.sql("""
				SELECT t.time, count(l.id) AS lots
				FROM generate_series(0, :points) AS n
				CROSS JOIN LATERAL (SELECT :from + n * make_interval(secs => :interval) AS time) t
				LEFT JOIN lot l ON l.started_at <= t.time AND (%1$s IS NULL OR %1$s > t.time)
				GROUP BY t.time
				ORDER BY t.time
				""".formatted(LEFT_AT))
			.params(params)
			.param("points", TREND_POINTS)
			.param("interval", (double) rangeSeconds / TREND_POINTS)
			.query((row, number) -> new TrendPoint(row.getObject("time", OffsetDateTime.class).toInstant(),
					row.getLong("lots")))
			.list();
	}

	private record Completed(long lots, Long cycleSeconds, Long processSeconds) {

	}

}
