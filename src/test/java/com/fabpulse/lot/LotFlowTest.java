package com.fabpulse.lot;

import static com.fabpulse.support.TestEmployees.OPERATOR;
import static com.fabpulse.support.TestEmployees.signedIn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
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

/** 批次依製程流程前進，扣留的原因，以及重工。 */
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

		// 標準時間 46 秒，超過之後再等 30 分鐘
		check(minute(30.7));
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
		String decision = "{\"disposition\":\"SCRAP\",\"note\":\"蝕刻過深\"}";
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

		dispose("{\"disposition\":\"SCRAP\",\"note\":\"b\"}").andExpect(status().isConflict());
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

	@Test
	void blockedMaterialHoldsLotsOnTheLineButNotFinishedOnes() throws Exception {
		expose("LOT-A", 4, "PR-1", 0);
		expose("LOT-B", 4, "PR-2", 4);
		expose("LOT-C", 4, "PR-1", 8);
		jdbc.sql("UPDATE lot SET status = 'COMPLETED', completed_at = now() WHERE lot_code = 'LOT-C'").update();

		block("PR-1").andExpect(status().isOk())
			.andExpect(jsonPath("$.blockedBy").value(OPERATOR))
			.andExpect(jsonPath("$.lotCount").value(2))
			.andExpect(jsonPath("$.unfinishedLotCount").value(1));

		mvc.perform(get("/api/v1/lots").param("status", "HOLD"))
			.andExpect(jsonPath("$.items[*].lotId", contains("LOT-A")))
			.andExpect(jsonPath("$.items[0].holdReason").value("MATERIAL_BLOCKED"));
		mvc.perform(get("/api/v1/lots").param("materialLotId", "PR-1"))
			.andExpect(jsonPath("$.items[*].lotId", containsInAnyOrder("LOT-A", "LOT-C")));
		mvc.perform(get("/api/v1/materials").param("blocked", "true"))
			.andExpect(jsonPath("$.items[*].materialLotId", contains("PR-1")));

		// 停用之後才開始使用的批次也要扣留
		expose("LOT-1", 4, "PR-1", 12);
		expectHold("MATERIAL_BLOCKED", "PR-1");

		block("PR-1").andExpect(status().isConflict());
		block("NOPE").andExpect(status().isNotFound());
	}

	@Test
	void reworkedLotIsExposedAgainAndMovesOn() throws Exception {
		expose("LOT-1", 4, "PR-1", 0);
		block("PR-1");
		rework().andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("WAITING"))
			.andExpect(jsonPath("$.currentStepNo").value(4))
			.andExpect(jsonPath("$.holdReason").value((Object) null))
			.andExpect(jsonPath("$.reworkCount").value(1));
		mvc.perform(get(LOT_URL + "/reworks"))
			.andExpect(jsonPath("$[0].holdReason").value("MATERIAL_BLOCKED"))
			.andExpect(jsonPath("$[0].operator").value(OPERATOR));

		expose("LOT-1", 4, "PR-2", 12);
		started("ETCH-01", 5, "ETCH-STI", 16);
		mvc.perform(get(LOT_URL)).andExpect(jsonPath("$.status").value("PROCESSING"));
		mvc.perform(get(LOT_URL + "/steps"))
			.andExpect(jsonPath("$[?(@.stepNo == 4)].materialLotId", contains("PR-1", "PR-2")));
	}

	@Test
	void wrongExposureCanBeReworkedWhileStillOnTheEquipment() throws Exception {
		started("LITHO-01", 4, "LITHO-WELL", 0);
		expectHold("MISPROCESS", "LITHO-WELL");

		rework().andExpect(jsonPath("$.status").value("WAITING")).andExpect(jsonPath("$.currentStepNo").value(4));

		// 第一次曝光的完成訊息晚到，不能當成重做完成
		completed("LITHO-01", 4, "LITHO-WELL", 3);
		mvc.perform(get(LOT_URL)).andExpect(jsonPath("$.currentStepNo").value(4));
	}

	@Test
	void lotCannotBeReworkedOnceEtched() throws Exception {
		started("ETCH-01", 5, "ETCH-GATE", 0);
		rework().andExpect(status().isConflict());
		mvc.perform(get(LOT_URL)).andExpect(jsonPath("$.status").value("HOLD"));
	}

	@Test
	void lotCannotBeReworkedWhenAnEarlierLayerUsedBlockedMaterial() throws Exception {
		expose("LOT-1", 4, "PR-1", 0);
		jdbc.sql("UPDATE lot SET current_step_no = 8 WHERE lot_code = 'LOT-1'").update();
		expose("LOT-1", 8, "PR-2", 5);
		block("PR-1");
		expectHold("MATERIAL_BLOCKED", "PR-1");
		rework().andExpect(status().isConflict());
	}

	@Test
	void releasedLotWaitsForTheFirstStepAndFollowsTheRoute() throws Exception {
		release("我的晶片-1").andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("WAITING"))
			.andExpect(jsonPath("$.currentStepNo").value(1))
			.andExpect(jsonPath("$.releasedBy").value(OPERATOR));
		release("我的晶片-1").andExpect(status().isConflict());

		started("WET-01", 1, "WET-PREOX", 0);
		mvc.perform(get("/api/v1/lots").param("released", "true"))
			.andExpect(jsonPath("$.items[*].lotId", contains("我的晶片-1")));

		report("LOT_STARTED", "我的晶片-1", "WET-01", 1, "WET-PREOX", 5);
		report("LOT_COMPLETED", "我的晶片-1", "WET-01", 1, "WET-PREOX", 8);
		mvc.perform(get("/api/v1/lots/{id}", "我的晶片-1"))
			.andExpect(jsonPath("$.status").value("WAITING"))
			.andExpect(jsonPath("$.currentStepNo").value(2));
	}

	@Test
	void releaseChecksTheNameAndTheLimit() throws Exception {
		for (String name : new String[] { "", "LOT-1", "demo-1", "a b", "a/b", "-a", "a".repeat(31) }) {
			release(name).andExpect(status().isBadRequest());
		}
		for (int i = 1; i <= 5; i++) {
			release("chip-" + i).andExpect(status().isCreated());
		}
		release("chip-6").andExpect(status().isConflict());
	}

	@Test
	void malformedMaterialIsRejected() {
		assertThat(send("LOT_STARTED", "LITHO-01",
				"{\"lotId\":\"LOT-1\",\"stepNo\":4,\"recipe\":\"LITHO-STI\",\"materialLotId\":7}", 0))
			.isEqualTo(IngestionResult.REJECTED);
	}

	private void expose(String lotId, int stepNo, String materialLotId, double minute) {
		String recipe = jdbc.sql("SELECT recipe FROM process_step WHERE step_no = ?")
			.param(stepNo)
			.query(String.class)
			.single();
		String data = "{\"lotId\":\"%s\",\"stepNo\":%d,\"recipe\":\"%s\",\"materialLotId\":\"%s\"}".formatted(lotId, stepNo,
				recipe, materialLotId);
		assertThat(send("LOT_STARTED", "LITHO-01", data, minute)).isEqualTo(IngestionResult.STORED);
		assertThat(send("LOT_COMPLETED", "LITHO-01", data, minute + 3)).isEqualTo(IngestionResult.STORED);
	}

	private ResultActions block(String materialLotId) throws Exception {
		return mvc.perform(post("/api/v1/materials/{id}/block", materialLotId).with(signedIn()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"reason\":\"供應商通知\"}"));
	}

	private ResultActions release(String lotId) throws Exception {
		return mvc.perform(post("/api/v1/lots").with(signedIn()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"lotId\":\"%s\"}".formatted(lotId)));
	}

	private ResultActions rework() throws Exception {
		return dispose("{\"disposition\":\"REWORK\",\"note\":\"去除光阻\"}");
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
		return mvc.perform(post(LOT_URL + "/dispose").with(signedIn()).contentType(MediaType.APPLICATION_JSON).content(body));
	}

}
