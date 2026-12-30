package com.fabpulse;

import static org.assertj.core.api.Assertions.assertThat;

import com.fabpulse.support.IntegrationTest;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

/** 確認展示用的假資料前後一致，並且不會蓋掉已有的資料。 */
@IntegrationTest
@TestPropertySource(properties = "spring.flyway.locations=classpath:db/migration,classpath:db/demo")
class DemoDataTest {

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private Flyway flyway;

	@Test
	void historyIsContinuousAndMatchesCurrentStatus() {
		assertThat(count("SELECT count(*) FROM equipment_status_history WHERE ended_at IS NULL")).isEqualTo(8);
		assertThat(count("""
				SELECT count(*) FROM (
				    SELECT previous_status, started_at,
				           lag(new_status) OVER w AS expected_status, lag(ended_at) OVER w AS expected_start
				    FROM equipment_status_history WINDOW w AS (PARTITION BY equipment_id ORDER BY started_at)) h
				WHERE expected_status IS NOT NULL
				  AND (previous_status <> expected_status OR started_at <> expected_start)
				""")).isZero();
		assertThat(count("""
				SELECT count(*) FROM equipment e JOIN equipment_status_history h ON h.equipment_id = e.id
				WHERE h.ended_at IS NULL AND h.new_status <> e.current_status
				""")).isZero();
	}

	@Test
	void alarmsCoverEveryHandlingStatusWithoutFutureTimes() {
		assertThat(count("SELECT count(DISTINCT status) FROM alarm")).isEqualTo(3);
		assertThat(count("SELECT count(DISTINCT alarm_type) FROM alarm")).isEqualTo(4);
		assertThat(count("""
				SELECT count(*) FROM alarm
				WHERE greatest(opened_at, acknowledged_at, resolved_at) > now() OR resolved_at < opened_at
				""")).isZero();
	}

	@Test
	void runningTheScriptAgainKeepsExistingData() {
		long before = count("SELECT count(*) FROM equipment_event");
		jdbc.sql("DELETE FROM flyway_schema_history WHERE version IS NULL").update();

		flyway.migrate();

		assertThat(before).isGreaterThan(800);
		assertThat(count("SELECT count(*) FROM equipment_event")).isEqualTo(before);
	}

	private long count(String sql) {
		return jdbc.sql(sql).query(Long.class).single();
	}

}
