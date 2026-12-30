package com.fabpulse;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.fabpulse.support.IntegrationTest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** 照 fabpulse.sql 開頭的說明建立一個新的資料庫，確認示範資料前後一致，而且重複執行不會改到資料。 */
@IntegrationTest
class DatabaseScriptTest {

	private static final String DATABASE = "script_test";

	private static final String SCRIPT = "/docker-entrypoint-initdb.d/fabpulse.sql";

	@Autowired
	private PostgreSQLContainer postgres;

	private JdbcClient jdbc;

	@BeforeEach
	void createDatabase() throws Exception {
		run("dropdb", "-U", postgres.getUsername(), "--if-exists", DATABASE);
		run("createdb", "-U", postgres.getUsername(), DATABASE);
		runScript();
		jdbc = JdbcClient.create(new DriverManagerDataSource(
				postgres.getJdbcUrl().replace("/" + postgres.getDatabaseName(), "/" + DATABASE), postgres.getUsername(),
				postgres.getPassword()));
	}

	@Test
	void historyIsContinuousAndMatchesCurrentStatus() {
		assertThat(count("SELECT count(*) FROM equipment_status_history WHERE ended_at IS NULL")).isEqualTo(16);
		assertThat(count("""
				SELECT count(*) FROM (
				    SELECT previous_status, new_status, started_at,
				           lag(new_status) OVER w AS expected_status, lag(ended_at) OVER w AS expected_start
				    FROM equipment_status_history WINDOW w AS (PARTITION BY equipment_id ORDER BY started_at)) h
				WHERE previous_status = new_status OR (expected_status IS NOT NULL
				  AND (previous_status <> expected_status OR started_at <> expected_start))
				""")).isZero();
		assertThat(count("""
				SELECT count(*) FROM equipment e JOIN equipment_status_history h ON h.equipment_id = e.id
				WHERE h.ended_at IS NULL AND h.new_status <> e.current_status
				""")).isZero();
		assertThat(jdbc.sql("SELECT equipment_code FROM equipment WHERE current_status <> 'RUN'")
			.query(String.class)
			.list()).containsExactly("ETCH-02");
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
	void coversAMonthOfHistoryAndAWeekOfReadings() {
		assertThat(count("""
				SELECT count(*) FROM (SELECT min(started_at) AS first FROM equipment_status_history GROUP BY equipment_id) h
				WHERE first < now() - INTERVAL '29 days'
				""")).isEqualTo(16);
		assertThat(count("""
				SELECT count(*) FROM (SELECT count(*) AS readings FROM equipment_event
				                      WHERE event_type = 'METRIC_REPORTED' GROUP BY equipment_id) m
				WHERE readings = 671
				""")).isEqualTo(16);
	}

	@Test
	void runningAgainKeepsExistingData() throws Exception {
		List<Long> before = rowCounts();
		assertThat(before).allMatch(rows -> rows > 0);

		runScript();

		assertThat(rowCounts()).isEqualTo(before);
	}

	@Test
	void demoDataIsNotAddedOnceEquipmentHasReported() throws Exception {
		jdbc.sql("TRUNCATE alarm, equipment_status_history, equipment_event").update();
		jdbc.sql("""
				INSERT INTO equipment_event (event_id, equipment_id, line_id, event_type, occurred_at, received_at, sequence, payload_json)
				SELECT 'real-1', id, line_id, 'HEARTBEAT', now(), now(), 1, '{}' FROM equipment WHERE equipment_code = 'ETCH-01'
				""").update();

		runScript();

		assertThat(rowCounts()).containsExactly(16L, 1L, 0L, 0L);
	}

	private List<Long> rowCounts() {
		return List.of(count("SELECT count(*) FROM equipment"), count("SELECT count(*) FROM equipment_event"),
				count("SELECT count(*) FROM equipment_status_history"), count("SELECT count(*) FROM alarm"));
	}

	private long count(String sql) {
		return jdbc.sql(sql).query(Long.class).single();
	}

	private void runScript() throws Exception {
		run("psql", "-U", postgres.getUsername(), "-d", DATABASE, "-v", "ON_ERROR_STOP=1", "-f", SCRIPT);
	}

	private void run(String... command) throws Exception {
		var result = postgres.execInContainer(command);
		assertThat(result.getExitCode()).as(result.getStderr()).isZero();
	}

}
