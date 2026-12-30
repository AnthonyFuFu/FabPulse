package com.fabpulse.event.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import com.fabpulse.event.dto.IncomingMessage;
import com.fabpulse.support.IntegrationTest;
import com.fabpulse.support.TestDatabase;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** 每一站的計時：進站開始算，超過標準時間警告，出站後解除。測試設定的 1 小時是 1 分鐘。 */
@IntegrationTest
class OvertimeWarningsTest {

	private static final long FURNACE_SECONDS = 449;

	private static final long CVD_SECONDS = 46;

	private final Instant base = Instant.now().truncatedTo(ChronoUnit.MILLIS).minus(Duration.ofMinutes(50));

	@Autowired
	private EventIngestionService ingestionService;

	@Autowired
	private OvertimeWarnings warnings;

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
	void everyStationStartsItsOwnTimer() throws Exception {
		send("LOT_STARTED", "A", "FURN-01", 2, "FURN-PADOX", 0);
		mvc.perform(get("/api/v1/lots/A"))
			.andExpect(jsonPath("$.equipmentId").value("FURN-01"))
			.andExpect(jsonPath("$.stepStandardMinutes").value(449))
			.andExpect(jsonPath("$.stepDueAt").value(at(FURNACE_SECONDS).toString()));

		send("LOT_COMPLETED", "A", "FURN-01", 2, "FURN-PADOX", 400);
		mvc.perform(get("/api/v1/lots/A"))
			.andExpect(jsonPath("$.equipmentId").value((Object) null))
			.andExpect(jsonPath("$.stepDueAt").value((Object) null))
			.andExpect(jsonPath("$.stepStandardMinutes").value((Object) null));

		send("LOT_STARTED", "A", "CVD-01", 3, "CVD-SIN", 500);
		mvc.perform(get("/api/v1/lots/A")).andExpect(jsonPath("$.stepDueAt").value(at(500 + CVD_SECONDS).toString()));
		mvc.perform(get("/api/v1/lots/A/steps"))
			.andExpect(jsonPath("$[1].standardMinutes").value(449))
			.andExpect(jsonPath("$[1].dueAt").value(at(FURNACE_SECONDS).toString()))
			.andExpect(jsonPath("$[3].dueAt").value((Object) null));
	}

	@Test
	void overtimeRaisesOneAlarmUntilTheLotLeaves() throws Exception {
		send("LOT_STARTED", "A", "CVD-01", 3, "CVD-SIN", 0);

		warnings.check(at(CVD_SECONDS + 9));
		alarms().andExpect(jsonPath("$.totalItems").value(0));

		warnings.check(at(CVD_SECONDS + 11));
		warnings.check(at(CVD_SECONDS + 16));
		alarms().andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].equipmentId").value("CVD-01"))
			.andExpect(jsonPath("$.items[0].status").value("OPEN"))
			.andExpect(jsonPath("$.items[0].message").value("A 做第 3 步（氮化矽沉積）超過標準時間，還沒出站"));

		send("LOT_COMPLETED", "A", "CVD-01", 3, "CVD-SIN", 120);
		alarms().andExpect(jsonPath("$.items[*].status", contains("RESOLVED")))
			.andExpect(jsonPath("$.items[0].resolutionNote").value("批次已經出站"));

		// 下一站超時是另一筆警報
		send("LOT_STARTED", "A", "LITHO-01", 4, "LITHO-STI", 130);
		warnings.check(at(300));
		alarms().andExpect(jsonPath("$.totalItems").value(2));
	}

	@Test
	void furnaceAlarmStaysUntilTheWholeBatchLeaves() throws Exception {
		send("LOT_STARTED", "A", "FURN-01", 2, "FURN-PADOX", 0);
		send("LOT_STARTED", "B", "FURN-01", 2, "FURN-PADOX", 0);
		warnings.check(at(FURNACE_SECONDS + 11));
		alarms().andExpect(jsonPath("$.items[0].message").value("A、B 做第 2 步（墊氧化層成長）超過標準時間，還沒出站"));

		send("LOT_COMPLETED", "A", "FURN-01", 2, "FURN-PADOX", 500);
		alarms().andExpect(jsonPath("$.items[0].status").value("OPEN"));
		send("LOT_COMPLETED", "B", "FURN-01", 2, "FURN-PADOX", 500);
		alarms().andExpect(jsonPath("$.items[0].status").value("RESOLVED"));
	}

	@Test
	void lotOnHoldIsNotWarnedAgain() throws Exception {
		send("LOT_STARTED", "A", "CVD-01", 3, "WRONG", 0);

		warnings.check(at(600));

		alarms().andExpect(jsonPath("$.totalItems").value(0));
	}

	private ResultActions alarms() throws Exception {
		return mvc.perform(get("/api/v1/alarms").param("alarmType", "PROCESS_OVERTIME"));
	}

	private Instant at(long seconds) {
		return base.plusSeconds(seconds);
	}

	private void send(String type, String lotId, String equipmentId, int stepNo, String recipe, long seconds) {
		String lineId = jdbc.sql("SELECT line_id FROM equipment WHERE equipment_code = ?")
			.param(equipmentId)
			.query(String.class)
			.single();
		String payload = """
				{"eventId":"%s","equipmentId":"%s","lineId":"%s","eventType":"%s","status":"RUN","occurredAt":"%s",
				 "sequence":%d,"data":{"lotId":"%s","stepNo":%d,"recipe":"%s"}}
				""".formatted(UUID.randomUUID(), equipmentId, lineId, type, at(seconds), at(seconds).toEpochMilli(),
				lotId, stepNo, recipe);
		assertThat(ingestionService.ingest(new IncomingMessage("test", lineId, equipmentId,
				payload.getBytes(StandardCharsets.UTF_8), Instant.now())))
			.isEqualTo(IngestionResult.STORED);
	}

}
