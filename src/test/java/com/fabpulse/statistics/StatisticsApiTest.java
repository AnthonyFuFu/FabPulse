package com.fabpulse.statistics;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import com.fabpulse.support.IntegrationTest;
import com.fabpulse.support.TestDatabase;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@IntegrationTest
class StatisticsApiTest {

	private static final String EQUIPMENT_URL = "/api/v1/equipment/ETCH-01";

	private final Instant start = Instant.now().truncatedTo(ChronoUnit.HOURS).minus(Duration.ofHours(10));

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MockMvc mvc;

	@BeforeEach
	@AfterEach
	void reset() {
		TestDatabase.reset(jdbc);
	}

	@Test
	void statusTimeIsClippedToTheRangeAndAddsUp() throws Exception {
		history("UNKNOWN", "RUN", 0, 100);
		history("RUN", "DOWN", 100, 110);
		history("DOWN", "UNKNOWN", 110, 115);
		history("UNKNOWN", "RUN", 115, 150);
		history("RUN", "IDLE", 150, null);
		alarm("EQUIPMENT_DOWN", "RESOLVED", 100, 103);
		alarm("EVENT_DELAYED", "OPEN", 120, null);

		metrics(-30, 180).andExpect(status().isOk())
			.andExpect(jsonPath("$.runSeconds").value(135 * 60))
			.andExpect(jsonPath("$.idleSeconds").value(30 * 60))
			.andExpect(jsonPath("$.downSeconds").value(10 * 60))
			.andExpect(jsonPath("$.unknownSeconds").value(35 * 60))
			.andExpect(jsonPath("$.statusChangeCount").value(5))
			.andExpect(jsonPath("$.downCount").value(1))
			.andExpect(jsonPath("$.averageRecoverySeconds").value(15 * 60))
			.andExpect(jsonPath("$.averageAcknowledgeSeconds").value(3 * 60))
			.andExpect(jsonPath("$.segments[*].status", contains("UNKNOWN", "RUN", "DOWN", "UNKNOWN", "RUN", "IDLE")));

		metrics(50, 105).andExpect(jsonPath("$.runSeconds").value(50 * 60))
			.andExpect(jsonPath("$.downSeconds").value(5 * 60))
			.andExpect(jsonPath("$.statusChangeCount").value(1))
			.andExpect(jsonPath("$.averageRecoverySeconds").value((Object) null))
			.andExpect(jsonPath("$.segments[0].startedAt").value(at(50).toString()));
	}

	@Test
	void equipmentWithoutRecordsIsUnknownForTheWholeRange() throws Exception {
		metrics(0, 60).andExpect(jsonPath("$.unknownSeconds").value(3600))
			.andExpect(jsonPath("$.segments", hasSize(1)))
			.andExpect(jsonPath("$.averageAcknowledgeSeconds").value((Object) null));
	}

	@Test
	void rangeDefaultsToLastDayAndNeverReachesTheFuture() throws Exception {
		mvc.perform(get(EQUIPMENT_URL + "/metrics")).andExpect(jsonPath("$.unknownSeconds").value(86_400));
		mvc.perform(get(EQUIPMENT_URL + "/metrics").param("to", "2999-01-01T00:00:00Z"))
			.andExpect(jsonPath("$.unknownSeconds").value(86_400));
	}

	@Test
	void rejectsUnreasonableRange() throws Exception {
		metrics(60, 0).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.detail").value("開始時間要早於結束時間，而且不能是未來的時間。"));
		metrics(-32 * 24 * 60, 0).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.detail").value("時間範圍最多 31 天。"));
		mvc.perform(get(EQUIPMENT_URL + "/readings").param("from", "yesterday"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("from"))
			.andExpect(content().string(not(containsString("java."))));
		mvc.perform(get("/api/v1/equipment/NOPE-01/metrics")).andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/equipment/NOPE-01/readings")).andExpect(status().isNotFound());
	}

	@Test
	void readingsAreAveragedPerIntervalAndSkipInvalidValues() throws Exception {
		event("METRIC_REPORTED", at(0), at(0), "{\"temperature\": 60, \"pressure\": 10}");
		event("METRIC_REPORTED", at(0).plusSeconds(10), at(0), "{\"temperature\": 61, \"pressure\": \"high\"}");
		event("METRIC_REPORTED", at(30), at(30), "{\"temperature\": null}");
		event("HEARTBEAT", at(40), at(40), "{\"temperature\": 99}");

		mvc.perform(get(EQUIPMENT_URL + "/readings").param("from", at(0).toString()).param("to", at(60).toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.intervalSeconds").value(30))
			.andExpect(jsonPath("$.items", hasSize(2)))
			.andExpect(jsonPath("$.items[0].time").value(at(0).toString()))
			.andExpect(jsonPath("$.items[0].temperature").value(60.5))
			.andExpect(jsonPath("$.items[0].pressure").value(10.0))
			.andExpect(jsonPath("$.items[1].temperature").value((Object) null));
	}

	@Test
	void dashboardSummarisesEquipmentAlarmsAndMessages() throws Exception {
		Instant now = Instant.now();
		jdbc.sql("UPDATE equipment SET current_status = 'DOWN' WHERE equipment_code = 'ETCH-01'").update();
		history("UNKNOWN", "RUN", 0, 10);
		history("RUN", "DOWN", 10, null);
		alarm("EQUIPMENT_DOWN", "ACKNOWLEDGED", 10, 12);
		alarm("EVENT_DELAYED", "OPEN", 11, null);
		event("HEARTBEAT", now, now, "{}");
		event("HEARTBEAT", now.minusSeconds(90), now, "{}");
		event("HEARTBEAT", at(0), at(0), "{}");
		rejected(now);
		rejected(at(0));

		mvc.perform(get("/api/v1/dashboard"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.equipmentTotal").value(16))
			.andExpect(jsonPath("$.statusCounts.DOWN").value(1))
			.andExpect(jsonPath("$.statusCounts.UNKNOWN").value(15))
			.andExpect(jsonPath("$.statusCounts.RUN").value(0))
			.andExpect(jsonPath("$.openAlarmCount").value(1))
			.andExpect(jsonPath("$.acknowledgedAlarmCount").value(1))
			.andExpect(jsonPath("$.lotsInProcess").value(0))
			.andExpect(jsonPath("$.lotsOnHold").value(0))
			.andExpect(jsonPath("$.recentStatusChanges[*].newStatus", contains("DOWN", "RUN")))
			.andExpect(jsonPath("$.messageQuality.storedCount").value(2))
			.andExpect(jsonPath("$.messageQuality.delayedCount").value(1))
			.andExpect(jsonPath("$.messageQuality.rejectedCount").value(1))
			.andExpect(jsonPath("$.messageQuality.recentRejections[0].reason").value("INVALID_JSON"));
	}

	@Test
	void monitoringShowsEveryEquipmentAndCountsPerInterval() throws Exception {
		history("UNKNOWN", "RUN", 0, null);
		alarm("EQUIPMENT_DOWN", "OPEN", 5, null);
		alarm("EVENT_DELAYED", "OPEN", 59, null);
		alarm("STATUS_FLAPPING", "OPEN", 60, null);
		lot(10, 70);

		mvc.perform(get("/api/v1/monitoring"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.intervalSeconds").value(3600))
			.andExpect(jsonPath("$.equipment", hasSize(16)))
			.andExpect(jsonPath("$.equipment[?(@.equipmentId == 'ETCH-01')].segments[*].status", contains("UNKNOWN", "RUN")))
			.andExpect(jsonPath("$.equipment[?(@.equipmentId == 'CVD-01')].segments[*].status", contains("UNKNOWN")))
			.andExpect(jsonPath("$.intervals[?(@.time == '" + at(0) + "')].alarms", contains(2)))
			.andExpect(jsonPath("$.intervals[?(@.time == '" + at(60) + "')].alarms", contains(1)))
			.andExpect(jsonPath("$.intervals[?(@.time == '" + at(0) + "')].heldLots", contains(1)))
			.andExpect(jsonPath("$.intervals[?(@.time == '" + at(60) + "')].completedLots", contains(1)));

		mvc.perform(get("/api/v1/monitoring").param("hours", "1")).andExpect(jsonPath("$.intervalSeconds").value(120));
		mvc.perform(get("/api/v1/monitoring").param("hours", "25")).andExpect(status().isBadRequest());
	}

	@Test
	void equipmentListShowsUnresolvedAlarmsAndLines() throws Exception {
		alarm("EQUIPMENT_DOWN", "ACKNOWLEDGED", 0, 1);
		alarm("EVENT_DELAYED", "OPEN", 0, null);
		alarm("STATUS_FLAPPING", "RESOLVED", 0, 1);

		mvc.perform(get("/api/v1/equipment").param("keyword", "ETCH"))
			.andExpect(jsonPath("$.items[*].unresolvedAlarmCount", contains(2, 0, 0)));
		mvc.perform(get(EQUIPMENT_URL)).andExpect(jsonPath("$.unresolvedAlarmCount").value(2));
		mvc.perform(get("/api/v1/lines")).andExpect(jsonPath("$", contains("LINE-01", "LINE-02", "LINE-03", "LINE-04")));
	}

	@Test
	void eventsCanBeFilteredByType() throws Exception {
		event("HEARTBEAT", at(0), at(0), "{}");
		event("STATUS_CHANGED", at(1), at(1), "{}");
		event("METRIC_REPORTED", at(2), at(2), "{}");

		mvc.perform(get(EQUIPMENT_URL + "/events").param("eventType", "STATUS_CHANGED,HEARTBEAT"))
			.andExpect(jsonPath("$.items[*].eventType", contains("STATUS_CHANGED", "HEARTBEAT")));
		mvc.perform(get(EQUIPMENT_URL + "/events")).andExpect(jsonPath("$.totalItems").value(3));
		mvc.perform(get(EQUIPMENT_URL + "/events").param("eventType", "NOPE")).andExpect(status().isBadRequest());
	}

	private ResultActions metrics(int fromMinute, int toMinute) throws Exception {
		return mvc.perform(get(URI.create(
				EQUIPMENT_URL + "/metrics?from=" + at(fromMinute) + "&to=" + at(toMinute))));
	}

	private Instant at(int minute) {
		return start.plus(Duration.ofMinutes(minute));
	}

	private void history(String previous, String current, int fromMinute, Integer toMinute) {
		jdbc.sql("""
				INSERT INTO equipment_status_history (equipment_id, previous_status, new_status, started_at, ended_at)
				SELECT id, :previous, :current, :from, :to::timestamptz FROM equipment WHERE equipment_code = 'ETCH-01'
				""")
			.param("previous", previous)
			.param("current", current)
			.param("from", utc(at(fromMinute)))
			.param("to", toMinute == null ? null : at(toMinute).toString())
			.update();
	}

	/** 扣留後重工，最後完成的批次。 */
	private void lot(int heldMinute, int completedMinute) {
		jdbc.sql("""
				WITH done AS (
				    INSERT INTO lot (lot_code, status, current_step_no, started_at, last_progress_at, completed_at)
				    VALUES ('LOT-1', 'COMPLETED', 16, :held, :completed, :completed) RETURNING id)
				INSERT INTO lot_rework (lot_id, step_no, hold_reason, held_at, operator, note, reworked_at)
				SELECT id, 4, 'STALLED', :held, 'a', 'b', :completed FROM done
				""").param("held", utc(at(heldMinute))).param("completed", utc(at(completedMinute))).update();
	}

	private void alarm(String type, String status, int openedMinute, Integer acknowledgedMinute) {
		jdbc.sql("""
				INSERT INTO alarm (equipment_id, alarm_type, severity, status, message, opened_at, acknowledged_at)
				SELECT id, :type, 'MAJOR', :status, 'test', :opened, :acknowledged::timestamptz
				FROM equipment WHERE equipment_code = 'ETCH-01'
				""")
			.param("type", type)
			.param("status", status)
			.param("opened", utc(at(openedMinute)))
			.param("acknowledged", acknowledgedMinute == null ? null : at(acknowledgedMinute).toString())
			.update();
	}

	private void event(String type, Instant occurredAt, Instant receivedAt, String data) {
		jdbc.sql("""
				INSERT INTO equipment_event (event_id, equipment_id, line_id, event_type, occurred_at, received_at,
				                             sequence, payload_json)
				SELECT gen_random_uuid()::text, id, line_id, :type, :occurred, :received, 1,
				       jsonb_build_object('data', :data::jsonb)
				FROM equipment WHERE equipment_code = 'ETCH-01'
				""")
			.param("type", type)
			.param("occurred", utc(occurredAt))
			.param("received", utc(receivedAt))
			.param("data", data)
			.update();
	}

	private void rejected(Instant receivedAt) {
		jdbc.sql("""
				INSERT INTO rejected_message (topic, payload, reason, detail, received_at)
				VALUES ('test/topic', '{', 'INVALID_JSON', 'test', :received)
				""").param("received", utc(receivedAt)).update();
	}

	private static OffsetDateTime utc(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}

}
