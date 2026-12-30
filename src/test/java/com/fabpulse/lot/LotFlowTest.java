package com.fabpulse.lot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import com.fabpulse.event.dto.IncomingMessage;
import com.fabpulse.event.service.EventIngestionService;
import com.fabpulse.event.service.IngestionResult;
import com.fabpulse.lot.service.LotTracker;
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

/** 批次依製程流程前進，以及三種扣留情況。 */
@IntegrationTest
class LotFlowTest {

	private static final String LOT_URL = "/api/v1/lots/LOT-1";

	private final Instant base = Instant.now().truncatedTo(ChronoUnit.MILLIS).minus(Duration.ofMinutes(20));

	@Autowired
	private EventIngestionService ingestionService;

	@Autowired
	private LotTracker lotTracker;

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
	void lotMovesToNextStepWithQueueDeadline() throws Exception {
		started("WET-01", 1, "WET-PREOX", 0);
		mvc.perform(get(LOT_URL)).andExpect(jsonPath("$.status").value("PROCESSING"));

		completed("WET-01", 1, "WET-PREOX", 3);

		mvc.perform(get(LOT_URL))
			.andExpect(jsonPath("$.status").value("WAITING"))
			.andExpect(jsonPath("$.currentStepNo").value(2))
			.andExpect(jsonPath("$.totalSteps").value(16))
			.andExpect(jsonPath("$.queueDeadline").value(minute(13).toString()));

		started("FURN-01", 2, "FURN-PADOX", 13);
		completed("FURN-01", 2, "FURN-PADOX", 16);

		mvc.perform(get(LOT_URL))
			.andExpect(jsonPath("$.currentStepNo").value(3))
			.andExpect(jsonPath("$.queueDeadline").value((Object) null));
		mvc.perform(get(LOT_URL + "/steps"))
			.andExpect(jsonPath("$", hasSize(16)))
			.andExpect(jsonPath("$[1].equipmentId").value("FURN-01"))
			.andExpect(jsonPath("$[1].waitedSeconds").value(600))
			.andExpect(jsonPath("$[2].equipmentId").value((Object) null));
	}

	@Test
	void lotIsCompletedAfterLastStep() throws Exception {
		started("CMP-01", 16, "CMP-METAL", 0);
		completed("CMP-01", 16, "CMP-METAL", 3);

		mvc.perform(get(LOT_URL))
			.andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.completedAt").value(minute(3).toString()));
	}

	@Test
	void startingAfterDeadlineHoldsTheLot() throws Exception {
		started("WET-01", 10, "WET-PREGATE", 0);
		completed("WET-01", 10, "WET-PREGATE", 3);
		started("FURN-01", 11, "FURN-GATEOX", 14);

		expectHold("QUEUE_TIME_EXCEEDED", "超過 10 分鐘還沒開始第 11 步（閘極氧化）");
	}

	@Test
	void waitingLotIsHeldOnceDeadlineAndGraceHavePassed() throws Exception {
		started("WET-01", 1, "WET-PREOX", 0);
		completed("WET-01", 1, "WET-PREOX", 3);

		check(minute(13).plusSeconds(59));
		mvc.perform(get(LOT_URL)).andExpect(jsonPath("$.status").value("WAITING"));

		check(minute(14).plusSeconds(1));
		expectHold("QUEUE_TIME_EXCEEDED", "超過 10 分鐘");
	}

	@Test
	void lotWithoutProgressIsHeld() throws Exception {
		started("CVD-01", 3, "CVD-SIN", 0);

		check(minute(29));
		mvc.perform(get(LOT_URL)).andExpect(jsonPath("$.status").value("PROCESSING"));

		check(minute(31));
		expectHold("STALLED", "第 3 步超過 30 分鐘沒有進度");
	}

	@Test
	void wrongRecipeEquipmentOrStepHoldsTheLot() throws Exception {
		started("ETCH-01", 5, "ETCH-GATE", 0);
		expectHold("MISPROCESS", "配方應該是 ETCH-STI，實際使用 ETCH-GATE");

		TestDatabase.reset(jdbc);
		started("CVD-01", 5, "ETCH-STI", 0);
		expectHold("MISPROCESS", "應該使用 ETCH 設備，實際使用 CVD-01");

		TestDatabase.reset(jdbc);
		started("CVD-01", 3, "CVD-SIN", 0);
		completed("CVD-01", 3, "CVD-SIN", 3);
		started("ETCH-01", 5, "ETCH-STI", 4);
		expectHold("MISPROCESS", "應該做第 4 步，實際做了第 5 步");

		TestDatabase.reset(jdbc);
		started("CVD-01", 3, "CVD-SIN", 0);
		started("LITHO-01", 4, "LITHO-STI", 4);
		expectHold("MISPROCESS", "第 3 步還沒有完成的紀錄");
	}

	@Test
	void heldLotStaysOnHoldUntilDisposedOnce() throws Exception {
		started("ETCH-01", 5, "ETCH-GATE", 0);
		completed("ETCH-01", 5, "ETCH-GATE", 3);
		mvc.perform(get(LOT_URL)).andExpect(jsonPath("$.status").value("HOLD"));

		dispose("{}").andExpect(status().isBadRequest());
		String decision = "{\"disposition\":\"SCRAP\",\"disposedBy\":\"operator-01\",\"note\":\"蝕刻過深\"}";
		dispose(decision).andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("CLOSED"))
			.andExpect(jsonPath("$.disposition").value("SCRAP"));
		dispose(decision).andExpect(status().isConflict());

		mvc.perform(get("/api/v1/lots/NOPE")).andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/lots/NOPE/steps")).andExpect(status().isNotFound());
	}

	@Test
	void lotInProcessCannotBeDisposed() throws Exception {
		started("CVD-01", 3, "CVD-SIN", 0);

		dispose("{\"disposition\":\"SCRAP\",\"disposedBy\":\"a\",\"note\":\"b\"}").andExpect(status().isConflict());
	}

	@Test
	void findsLotsThatPassedAnEquipmentDuringAPeriod() throws Exception {
		report("LOT_STARTED", "LOT-A", "ETCH-01", 5, "ETCH-STI", 0);
		report("LOT_COMPLETED", "LOT-A", "ETCH-01", 5, "ETCH-STI", 3);
		report("LOT_STARTED", "LOT-B", "ETCH-01", 5, "ETCH-STI", 6);
		report("LOT_STARTED", "LOT-C", "ETCH-02", 5, "ETCH-GATE", 6);

		mvc.perform(get("/api/v1/lots").param("equipmentId", "ETCH-01").param("from", minute(5).toString()))
			.andExpect(jsonPath("$.items[*].lotId", contains("LOT-B")));
		mvc.perform(get("/api/v1/lots").param("equipmentId", "ETCH-01").param("to", minute(5).toString()))
			.andExpect(jsonPath("$.items[*].lotId", contains("LOT-A")));
		// 扣留中的排在最前面
		mvc.perform(get("/api/v1/lots").param("keyword", "lot-"))
			.andExpect(jsonPath("$.items[*].lotId", contains("LOT-C", "LOT-A", "LOT-B")))
			.andExpect(jsonPath("$.totalItems").value(3));
		mvc.perform(get("/api/v1/lots").param("status", "WAITING,HOLD").param("size", "1"))
			.andExpect(jsonPath("$.totalPages").value(2));
	}

	@Test
	void incompleteOrUnknownStepsAreRejected() {
		assertThat(send("LOT_STARTED", "ETCH-01", "{\"lotId\":\"LOT-1\"}", 0)).isEqualTo(IngestionResult.REJECTED);
		assertThat(report("LOT_STARTED", "LOT-1", "ETCH-01", 99, "ETCH-STI", 0)).isEqualTo(IngestionResult.REJECTED);
		assertThat(jdbc.sql("SELECT count(*) FROM equipment_event").query(Long.class).single()).isZero();
	}

	@Test
	void readingBeyondThreeSigmaRaisesOneAlarm() throws Exception {
		send("METRIC_REPORTED", "ETCH-01", "{\"temperature\":68.6,\"pressure\":10.8}", 18);
		mvc.perform(get("/api/v1/alarms").param("alarmType", "PROCESS_OUT_OF_CONTROL"))
			.andExpect(jsonPath("$.totalItems").value(0));

		send("METRIC_REPORTED", "ETCH-01", "{\"temperature\":68.7,\"pressure\":\"high\"}", 19);
		send("METRIC_REPORTED", "ETCH-01", "{\"temperature\":70}", 19.5);

		mvc.perform(get("/api/v1/alarms").param("alarmType", "PROCESS_OUT_OF_CONTROL"))
			.andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].message").value("溫度 68.7，管制界限 61.4～68.6"));
	}

	private void started(String equipmentId, int stepNo, String recipe, double minute) {
		assertThat(report("LOT_STARTED", "LOT-1", equipmentId, stepNo, recipe, minute)).isEqualTo(IngestionResult.STORED);
	}

	private void completed(String equipmentId, int stepNo, String recipe, double minute) {
		assertThat(report("LOT_COMPLETED", "LOT-1", equipmentId, stepNo, recipe, minute))
			.isEqualTo(IngestionResult.STORED);
	}

	private IngestionResult report(String type, String lotId, String equipmentId, int stepNo, String recipe,
			double minute) {
		return send(type, equipmentId,
				"{\"lotId\":\"%s\",\"stepNo\":%d,\"recipe\":\"%s\"}".formatted(lotId, stepNo, recipe), minute);
	}

	private IngestionResult send(String type, String equipmentId, String data, double minute) {
		String lineId = jdbc.sql("SELECT line_id FROM equipment WHERE equipment_code = ?")
			.param(equipmentId)
			.query(String.class)
			.single();
		Instant at = minute(minute);
		String payload = """
				{"eventId":"%s","equipmentId":"%s","lineId":"%s","eventType":"%s","status":"RUN","occurredAt":"%s",
				 "sequence":%d,"data":%s}
				""".formatted(UUID.randomUUID(), equipmentId, lineId, type, at, at.toEpochMilli(), data);
		return ingestionService.ingest(new IncomingMessage("test", lineId, equipmentId,
				payload.getBytes(StandardCharsets.UTF_8), Instant.now()));
	}

	private Instant minute(double minute) {
		return base.plusSeconds((long) (minute * 60));
	}

	private void check(Instant now) {
		transaction.executeWithoutResult(status -> lotTracker.holdIfOverdue("LOT-1", now));
	}

	private void expectHold(String reason, String message) throws Exception {
		mvc.perform(get(LOT_URL))
			.andExpect(jsonPath("$.status").value("HOLD"))
			.andExpect(jsonPath("$.holdReason").value(reason))
			.andExpect(jsonPath("$.holdMessage", containsString(message)));
	}

	private ResultActions dispose(String body) throws Exception {
		return mvc.perform(post(LOT_URL + "/dispose").contentType(MediaType.APPLICATION_JSON).content(body));
	}

}
