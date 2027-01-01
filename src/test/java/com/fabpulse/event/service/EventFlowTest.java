package com.fabpulse.event.service;

import static com.fabpulse.support.TestEmployees.OPERATOR;
import static com.fabpulse.support.TestEmployees.signedIn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.fabpulse.alarm.service.AlarmProperties;
import com.fabpulse.alarm.service.AlarmRules;
import com.fabpulse.equipment.repository.EquipmentRepository;
import com.fabpulse.equipment.service.EquipmentStatusService;
import com.fabpulse.event.dto.IncomingMessage;
import com.fabpulse.support.IntegrationTest;
import com.fabpulse.support.TestDatabase;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/** 從收到事件到狀態、歷史與警報的完整流程。 */
@IntegrationTest
class EventFlowTest {

	private static final String EQUIPMENT_URL = "/api/v1/equipment/ETCH-01";

	private final Instant base = Instant.now().truncatedTo(ChronoUnit.MILLIS).minusSeconds(20);

	@Autowired
	private EventIngestionService ingestionService;

	@Autowired
	private EquipmentRepository equipmentRepository;

	@Autowired
	private EquipmentStatusService statusService;

	@Autowired
	private AlarmRules alarmRules;

	@Autowired
	private AlarmProperties alarmProperties;

	@Autowired
	private TransactionTemplate transaction;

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
	void statusChangesAreRecordedAsContinuousHistory() throws Exception {
		send("RUN", base, 1);
		send("RUN", base.plusSeconds(1), 2);
		send("IDLE", base.plusSeconds(2), 3);

		mvc.perform(get(EQUIPMENT_URL))
			.andExpect(jsonPath("$.currentStatus").value("IDLE"))
			.andExpect(jsonPath("$.lastEventAt").value(base.plusSeconds(2).toString()));
		mvc.perform(get(EQUIPMENT_URL + "/status-history"))
			.andExpect(jsonPath("$.items[*].newStatus", contains("IDLE", "RUN")))
			.andExpect(jsonPath("$.items[*].previousStatus", contains("RUN", "UNKNOWN")))
			.andExpect(jsonPath("$.items[0].endedAt").value((Object) null))
			.andExpect(jsonPath("$.items[1].startedAt").value(base.toString()))
			.andExpect(jsonPath("$.items[1].endedAt").value(base.plusSeconds(2).toString()));
	}

	@Test
	void olderEventIsKeptButDoesNotOverwriteStatus() throws Exception {
		send("RUN", base, 10);
		send("DOWN", base.minusSeconds(5), 9);

		mvc.perform(get(EQUIPMENT_URL)).andExpect(jsonPath("$.currentStatus").value("RUN"));
		mvc.perform(get(EQUIPMENT_URL + "/events"))
			.andExpect(jsonPath("$.items[*].processingStatus", contains("APPLIED", "STALE")));
		alarms("").andExpect(jsonPath("$.items", hasSize(0)));
	}

	@Test
	void sequenceResetOrClockCorrectionIsStillAccepted() throws Exception {
		send("RUN", base, 1000);
		send("IDLE", base.plusSeconds(1), 1);
		mvc.perform(get(EQUIPMENT_URL)).andExpect(jsonPath("$.currentStatus").value("IDLE"));

		send("RUN", base.minusSeconds(3), 2);
		mvc.perform(get(EQUIPMENT_URL)).andExpect(jsonPath("$.currentStatus").value("RUN"));
		mvc.perform(get(EQUIPMENT_URL + "/status-history")).andExpect(jsonPath("$.items", hasSize(3)));
	}

	@Test
	void downAlarmIsRaisedOnceAndHandledByOperator() throws Exception {
		send("RUN", base, 1);
		send("DOWN", base.plusSeconds(1), 2);
		send("DOWN", base.plusSeconds(2), 3);
		alarms("").andExpect(jsonPath("$.items", hasSize(1)))
			.andExpect(jsonPath("$.items[0].alarmType").value("EQUIPMENT_DOWN"))
			.andExpect(jsonPath("$.items[0].severity").value("CRITICAL"))
			.andExpect(jsonPath("$.items[0].status").value("OPEN"))
			.andExpect(jsonPath("$.items[0].alarmCode").value("VACUUM_LOW"));

		resolve().andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value("請先確認處理，再解除警報。"));
		acknowledge().andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("ACKNOWLEDGED"))
			.andExpect(jsonPath("$.acknowledgedBy").value(OPERATOR));
		acknowledge().andExpect(status().isConflict());
		resolve().andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value("設備 ETCH-01 還沒恢復，不能解除警報。"));

		send("RUN", base.plusSeconds(3), 4);
		alarms("").andExpect(jsonPath("$.items[0].status").value("ACKNOWLEDGED"));
		resolve().andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("RESOLVED"))
			.andExpect(jsonPath("$.resolutionNote").value("已更換真空幫浦"));
		resolve().andExpect(status().isConflict());

		send("DOWN", base.plusSeconds(4), 5);
		alarms("").andExpect(jsonPath("$.items[*].status", contains("OPEN", "RESOLVED")));
	}

	@Test
	void silentEquipmentBecomesUnknownAndRecoversAutomatically() throws Exception {
		send("RUN", base, 1);
		OfflineDetector detector = detectorReceivingSince(Instant.EPOCH);
		detector.check();
		mvc.perform(get(EQUIPMENT_URL)).andExpect(jsonPath("$.currentStatus").value("RUN"));

		silenceFor(Duration.ofSeconds(31));
		detector.check();
		detector.check();
		mvc.perform(get(EQUIPMENT_URL)).andExpect(jsonPath("$.currentStatus").value("UNKNOWN"));
		alarms("").andExpect(jsonPath("$.items", hasSize(1)))
			.andExpect(jsonPath("$.items[0].alarmType").value("EQUIPMENT_OFFLINE"));

		send("RUN", Instant.now(), 2);
		mvc.perform(get(EQUIPMENT_URL)).andExpect(jsonPath("$.currentStatus").value("RUN"));
		alarms("").andExpect(jsonPath("$.items[0].status").value("RESOLVED"))
			.andExpect(jsonPath("$.items[0].resolvedBy").value("system"));
	}

	@Test
	void backendProblemsAreNotReportedAsOfflineEquipment() throws Exception {
		send("RUN", base, 1);
		silenceFor(Duration.ofMinutes(10));

		detectorReceivingSince(null).check();
		detectorReceivingSince(Instant.now().minusSeconds(5)).check();

		mvc.perform(get(EQUIPMENT_URL)).andExpect(jsonPath("$.currentStatus").value("RUN"));
		alarms("").andExpect(jsonPath("$.items", hasSize(0)));
	}

	@Test
	void equipmentThatNeverReportedHasNoOfflineAlarm() throws Exception {
		detectorReceivingSince(Instant.EPOCH).check();

		alarms("").andExpect(jsonPath("$.items", hasSize(0)));
	}

	@Test
	void lateEventRaisesDelayedAlarmOnce() throws Exception {
		send("RUN", Instant.now().minusSeconds(120), 1);
		send("RUN", Instant.now().minusSeconds(119), 2);

		alarms("").andExpect(jsonPath("$.items", hasSize(1)))
			.andExpect(jsonPath("$.items[0].alarmType").value("EVENT_DELAYED"));
	}

	@Test
	void frequentRunDownChangesRaiseFlappingAlarm() throws Exception {
		send("RUN", base, 1);
		for (int i = 0; i < 5; i++) {
			send(i % 2 == 0 ? "DOWN" : "RUN", base.plusSeconds(i + 1), i + 2);
		}
		alarms("?alarmType=STATUS_FLAPPING").andExpect(jsonPath("$.items", hasSize(0)));

		send("RUN", base.plusSeconds(6), 7);
		alarms("?alarmType=STATUS_FLAPPING").andExpect(jsonPath("$.items", hasSize(1)))
			.andExpect(jsonPath("$.items[0].message").value("5 分鐘內在 RUN 與 DOWN 之間切換 6 次"));
	}

	@Test
	void alarmsCanBeFiltered() throws Exception {
		send("DOWN", base, 1);
		send("DOWN", Instant.now().minusSeconds(120), 1, "CMP-01");

		alarms("?equipmentId=CMP-01").andExpect(jsonPath("$.items[*].equipmentId", contains("CMP-01", "CMP-01")));
		alarms("?severity=MINOR").andExpect(jsonPath("$.items[*].alarmType", contains("EVENT_DELAYED")));
		alarms("?status=OPEN,ACKNOWLEDGED").andExpect(jsonPath("$.totalItems").value(3));
		alarms("?status=RESOLVED").andExpect(jsonPath("$.totalItems").value(0));
		alarms("?from=" + Instant.now().plusSeconds(60)).andExpect(jsonPath("$.totalItems").value(0));
		alarms("?to=" + Instant.now().plusSeconds(60)).andExpect(jsonPath("$.totalItems").value(3));
		alarms("?severity=HUGE").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("severity"));
	}

	@Test
	void alarmRequestsAreValidated() throws Exception {
		mvc.perform(get("/api/v1/alarms/999999")).andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/alarms/abc")).andExpect(status().isBadRequest());
		mvc.perform(post("/api/v1/alarms/999999/acknowledge").with(signedIn())).andExpect(status().isNotFound());
		mvc.perform(post("/api/v1/alarms/999999/resolve").with(signedIn()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"resolutionNote\":\" \"}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("resolutionNote"));
		mvc.perform(post("/api/v1/alarms/999999/resolve").with(signedIn()).contentType(MediaType.APPLICATION_JSON).content("not json"))
			.andExpect(status().isBadRequest());
	}

	private void send(String status, Instant occurredAt, long sequence) {
		send(status, occurredAt, sequence, "ETCH-01");
	}

	private void send(String status, Instant occurredAt, long sequence, String equipmentId) {
		String payload = """
				{"eventId":"%s","equipmentId":"%s","lineId":"LINE-01","eventType":"HEARTBEAT","status":"%s",
				 "occurredAt":"%s","sequence":%d,"data":{"alarmCode":"VACUUM_LOW","message":"Vacuum pressure below threshold"}}
				""".formatted(UUID.randomUUID(), equipmentId, status, occurredAt, sequence);
		assertThat(ingestionService.ingest(new IncomingMessage("test", "LINE-01", equipmentId,
				payload.getBytes(StandardCharsets.UTF_8), Instant.now())))
			.isEqualTo(IngestionResult.STORED);
	}

	private void silenceFor(Duration duration) {
		jdbc.sql("UPDATE equipment SET last_received_at = now() - make_interval(secs => :seconds) WHERE equipment_code = 'ETCH-01'")
			.param("seconds", duration.toSeconds())
			.update();
	}

	private OfflineDetector detectorReceivingSince(Instant since) {
		return new OfflineDetector(equipmentRepository, statusService, alarmRules, alarmProperties,
				() -> Optional.ofNullable(since), transaction, Clock.systemUTC());
	}

	private ResultActions alarms(String query) throws Exception {
		return mvc.perform(get(URI.create("/api/v1/alarms" + query)));
	}

	private ResultActions acknowledge() throws Exception {
		return mvc.perform(post("/api/v1/alarms/{id}/acknowledge", newestAlarmId()).with(signedIn()));
	}

	private ResultActions resolve() throws Exception {
		return mvc.perform(post("/api/v1/alarms/{id}/resolve", newestAlarmId()).with(signedIn()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"resolutionNote\":\"已更換真空幫浦\"}"));
	}

	private Long newestAlarmId() {
		List<Long> ids = jdbc.sql("SELECT id FROM alarm ORDER BY id DESC LIMIT 1").query(Long.class).list();
		return ids.getFirst();
	}

}
