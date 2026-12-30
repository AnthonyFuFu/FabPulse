package com.fabpulse.monitoring;

import java.util.HashMap;
import java.util.Map;

import com.fabpulse.alarm.domain.AlarmStatus;
import com.fabpulse.alarm.domain.AlarmType;
import com.fabpulse.equipment.domain.EquipmentStatus;
import com.fabpulse.lot.domain.LotStatus;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 目前的設備狀態、未解除警報數與在製批次；定期從資料庫更新，不讓 Prometheus 每次抓取都查詢資料庫。 */
@Component
class CurrentStateMetrics {

	private static final Logger log = LoggerFactory.getLogger(CurrentStateMetrics.class);

	private static final String COUNT_SQL = """
			SELECT current_status AS name, count(*) AS total FROM equipment GROUP BY current_status
			UNION ALL
			SELECT alarm_type || '/' || status, count(*) FROM alarm WHERE status <> 'RESOLVED' GROUP BY alarm_type, status
			UNION ALL
			SELECT 'LOT/' || status, count(*) FROM lot WHERE status IN ('WAITING', 'PROCESSING', 'HOLD') GROUP BY status
			""";

	private final JdbcClient jdbc;

	/** 是 null 代表目前查不到，指標會是 NaN，不會用舊的數字假裝正常。 */
	private volatile Map<String, Long> counts;

	CurrentStateMetrics(JdbcClient jdbc, MeterRegistry registry) {
		this.jdbc = jdbc;
		for (EquipmentStatus status : EquipmentStatus.values()) {
			Gauge.builder("fabpulse.equipment.current.state", () -> count(status.name()))
				.description("各狀態的設備數")
				.tag("status", status.name())
				.register(registry);
		}
		for (AlarmType type : AlarmType.values()) {
			for (AlarmStatus status : new AlarmStatus[] { AlarmStatus.OPEN, AlarmStatus.ACKNOWLEDGED }) {
				Gauge.builder("fabpulse.open.alarms", () -> count(type + "/" + status))
					.description("還沒解除的警報數")
					.tag("type", type.name())
					.tag("status", status.name())
					.register(registry);
			}
		}
		for (LotStatus status : new LotStatus[] { LotStatus.WAITING, LotStatus.PROCESSING, LotStatus.HOLD }) {
			Gauge.builder("fabpulse.lots.in.process", () -> count("LOT/" + status))
				.description("還在產線上的批次")
				.tag("status", status.name())
				.register(registry);
		}
	}

	@Scheduled(fixedDelayString = "${fabpulse.monitoring.refresh-interval}")
	void refresh() {
		try {
			Map<String, Long> latest = new HashMap<>();
			jdbc.sql(COUNT_SQL).query(row -> {
				latest.put(row.getString("name"), row.getLong("total"));
			});
			counts = latest;
		}
		catch (DataAccessException exception) {
			counts = null;
			log.warn("Cannot refresh state metrics: {}", exception.getMostSpecificCause().toString());
		}
	}

	private double count(String name) {
		Map<String, Long> current = counts;
		return current == null ? Double.NaN : current.getOrDefault(name, 0L);
	}

}
