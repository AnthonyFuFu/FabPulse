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
		assertThat(count("SELECT count(DISTINCT alarm_type) FROM alarm")).isEqualTo(5);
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
	void demoLotsFollowTheRoute() {
		assertThat(count("SELECT count(*) FROM lot")).isEqualTo(130);
		assertThat(count("SELECT count(*) FROM lot WHERE status = 'HOLD'")).isEqualTo(2);
		assertThat(count("SELECT count(DISTINCT hold_reason) FROM lot")).isEqualTo(3);
		assertThat(count("""
				SELECT count(*) FROM lot
				WHERE last_progress_at < started_at OR greatest(completed_at, held_at, disposed_at) > now()
				   OR (status IN ('HOLD', 'CLOSED')) <> (held_at IS NOT NULL) OR (status = 'CLOSED') <> (disposed_at IS NOT NULL)
				   OR (status = 'COMPLETED') <> (completed_at IS NOT NULL)
				""")).isZero();
		// 做過的步驟連續、設備種類正確，沒有被扣留的批次也沒有超過等待時限
		assertThat(count("""
				SELECT count(*) FROM (
				    SELECT s.*, l.status, p.equipment_group, p.max_queue_minutes, e.equipment_code,
				           lag(s.step_no, 1, 0) OVER w AS previous_step, lag(s.ended_at) OVER w AS previous_end
				    FROM lot_step s JOIN lot l ON l.id = s.lot_id JOIN process_step p ON p.step_no = s.step_no
				    JOIN equipment e ON e.id = s.equipment_id
				    WINDOW w AS (PARTITION BY s.lot_id ORDER BY s.step_no)) t
				WHERE step_no <> previous_step + 1 OR started_at <= previous_end
				   OR equipment_code NOT LIKE equipment_group || '-%'
				   OR started_at > previous_end + max_queue_minutes * INTERVAL '1 minute'
				""")).isZero();
	}

	@Test
	void demoLoansAreConsistentAndKeepLotsAway() {
		assertThat(count("SELECT count(DISTINCT status) FROM equipment_loan")).isEqualTo(6);
		// 時間與狀態一致，而且不會借給自己的部門
		assertThat(count("""
				SELECT count(*) FROM equipment_loan l JOIN equipment e ON e.id = l.equipment_id
				JOIN equipment_group g ON g.code = split_part(e.equipment_code, '-', 1)
				WHERE g.department_code = l.department_code OR greatest(l.started_at, l.returned_at, l.created_at) > now()
				   OR (l.status IN ('IN_USE', 'RETURNED')) <> (l.started_at IS NOT NULL)
				   OR (l.status = 'RETURNED') <> (l.returned_at IS NOT NULL)
				""")).isZero();
		assertThat(count("""
				SELECT count(*) FROM equipment_loan a JOIN equipment_loan b ON b.equipment_id = a.equipment_id AND b.id > a.id
				WHERE a.status NOT IN ('REJECTED', 'CANCELLED') AND b.status NOT IN ('REJECTED', 'CANCELLED')
				  AND a.planned_start < b.planned_end AND b.planned_start < a.planned_end
				""")).isZero();
		assertThat(count("SELECT count(*) FROM equipment_loan_log WHERE acted_at > now()")).isZero();
		assertThat(count("""
				SELECT count(*) FROM lot_step s JOIN equipment_loan l ON l.equipment_id = s.equipment_id
				WHERE l.started_at < s.ended_at AND (l.returned_at IS NULL OR l.returned_at > s.started_at)
				""")).isZero();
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
		jdbc.sql("TRUNCATE alarm, equipment_status_history, equipment_event, lot, lot_step, equipment_loan, equipment_loan_log").update();
		jdbc.sql("""
				INSERT INTO equipment_event (event_id, equipment_id, line_id, event_type, occurred_at, received_at, sequence, payload_json)
				SELECT 'real-1', id, line_id, 'HEARTBEAT', now(), now(), 1, '{}' FROM equipment WHERE equipment_code = 'ETCH-01'
				""").update();

		runScript();

		assertThat(rowCounts()).containsExactly(16L, 1L, 0L, 0L, 0L, 0L, 0L, 0L);
	}

	private List<Long> rowCounts() {
		return List.of(count("SELECT count(*) FROM equipment"), count("SELECT count(*) FROM equipment_event"),
				count("SELECT count(*) FROM equipment_status_history"), count("SELECT count(*) FROM alarm"), count("SELECT count(*) FROM lot"),
				count("SELECT count(*) FROM lot_step"), count("SELECT count(*) FROM equipment_loan"),
				count("SELECT count(*) FROM equipment_loan_log"));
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
