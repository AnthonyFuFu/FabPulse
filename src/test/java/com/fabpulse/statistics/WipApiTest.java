package com.fabpulse.statistics;

import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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

/** 在製量、生產週期、瓶頸站與投片建議。 */
@IntegrationTest
class WipApiTest {

	/** 統計範圍的開始；範圍是之後的 10 小時。 */
	private final Instant start = Instant.now().truncatedTo(ChronoUnit.SECONDS).minus(Duration.ofHours(10));

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MockMvc mvc;

	@BeforeEach
	@AfterEach
	void reset() {
		TestDatabase.reset(jdbc);
		jdbc.sql("UPDATE equipment SET current_status = 'RUN'").update();
	}

	@Test
	void averagesFollowLittlesLaw() throws Exception {
		// 兩批各 5 小時，加上範圍開始前 2 小時就投片、在範圍內第 2 小時完成的一批
		lot("LOT-1", "COMPLETED", 16, 0, 5);
		lot("LOT-2", "COMPLETED", 16, 5, 9.5);
		lot("LOT-3", "COMPLETED", 16, -2, 2);
		step("LOT-1", "WET-01", 1, 0, 2);
		step("LOT-1", "CMP-01", 16, 3, 4);

		wip().andExpect(status().isOk())
			.andExpect(jsonPath("$.completedLots").value(3))
			.andExpect(jsonPath("$.averageWip").value(closeTo((5 + 4.5 + 2) / 10, 0.001)))
			.andExpect(jsonPath("$.averageCycleSeconds").value((int) ((5 + 4.5 + 4) / 3 * 3600)))
			.andExpect(jsonPath("$.averageProcessSeconds").value(3 * 3600))
			.andExpect(jsonPath("$.littleCycleSeconds").value(13_800))
			.andExpect(jsonPath("$.trend.length()").value(49))
			.andExpect(jsonPath("$.trend[0].lots").value(2))
			.andExpect(jsonPath("$.trend[48].lots").value(0));
	}

	@Test
	void countsLotsPerGroupAndFindsTheBottleneck() throws Exception {
		lot("LOT-1", "PROCESSING", 1, 6, null);
		lot("LOT-2", "WAITING", 10, 6, null);
		lot("LOT-3", "HOLD", 10, 6, null);
		lot("LOT-4", "WAITING", 4, 6, null);
		// 只有一台的濕洗用了 4 小時，三台的曝光一共用了 6 小時，濕洗的利用率比較高
		step("LOT-1", "WET-01", 1, 6, null);
		// 同一台設備同時加工的批次，重疊的時間只算一次
		step("LOT-2", "WET-01", 1, 7, 9);
		step("LOT-4", "LITHO-01", 4, 0, 6);

		wip().andExpect(jsonPath("$.waiting").value(2))
			.andExpect(jsonPath("$.processing").value(1))
			.andExpect(jsonPath("$.onHold").value(1))
			.andExpect(jsonPath("$.groups[0].code").value("WET"))
			.andExpect(jsonPath("$.groups[0].waiting").value(1))
			.andExpect(jsonPath("$.groups[0].onHold").value(1))
			.andExpect(jsonPath("$.groups[0].utilization").value(closeTo(0.4, 0.001)))
			.andExpect(jsonPath("$.groups[?(@.code == 'LITHO')].equipmentTotal").value(3))
			.andExpect(jsonPath("$.release.bottleneckGroup").value("濕式清洗"))
			.andExpect(jsonPath("$.release.bottleneckWip").value(2))
			.andExpect(jsonPath("$.release.advised").value(true))
			.andExpect(jsonPath("$.averageCycleSeconds").value((Object) null))
			.andExpect(jsonPath("$.littleCycleSeconds").value((Object) null));
	}

	@Test
	void advisesAgainstReleaseWhenBottleneckIsOverTheLimit() throws Exception {
		for (int i = 1; i <= 7; i++) {
			lot("LOT-" + i, "WAITING", 10, 6, null);
		}
		step("LOT-1", "WET-01", 1, 6, 8);

		wip().andExpect(jsonPath("$.release.advised").value(false))
			.andExpect(jsonPath("$.release.reason").value("瓶頸站「濕式清洗」有 7 批，超過上限 6 批，降下來之前不要投片。"));
	}

	@Test
	void advisesAgainstReleaseWhenBottleneckIsDownOrBorrowed() throws Exception {
		lot("LOT-1", "WAITING", 10, 6, null);
		step("LOT-1", "WET-01", 1, 6, 8);
		jdbc.sql("""
				INSERT INTO equipment_loan (equipment_id, department_code, purpose, reason, planned_start, planned_end, status, started_at)
				SELECT id, 'RD', 'PROCESS_DEVELOPMENT', '實驗', now(), now() + INTERVAL '1 hour', 'QUALIFYING', now()
				FROM equipment WHERE equipment_code = 'WET-01'
				""").update();
		wip().andExpect(jsonPath("$.groups[0].available").value(0))
			.andExpect(jsonPath("$.release.advised").value(false))
			.andExpect(jsonPath("$.release.reason", containsString("沒有可以生產的設備")));

		jdbc.sql("TRUNCATE equipment_loan, equipment_loan_log").update();
		wip().andExpect(jsonPath("$.release.advised").value(true));
		jdbc.sql("UPDATE equipment SET current_status = 'DOWN' WHERE equipment_code = 'WET-01'").update();
		wip().andExpect(jsonPath("$.release.advised").value(false));
	}

	@Test
	void emptyLineHasNoBottleneck() throws Exception {
		wip().andExpect(jsonPath("$.averageWip").value(0.0))
			.andExpect(jsonPath("$.release.bottleneckGroup").value((Object) null))
			.andExpect(jsonPath("$.release.advised").value(true));
	}

	private ResultActions wip() throws Exception {
		return mvc.perform(get(URI.create("/api/v1/wip?from=" + start + "&to=" + start.plus(Duration.ofHours(10)))));
	}

	private void lot(String code, String status, int stepNo, double startHour, Double completedHour) {
		jdbc.sql("""
				INSERT INTO lot (lot_code, status, current_step_no, started_at, last_progress_at, completed_at)
				VALUES (:code, :status, :stepNo, :start, :start, CAST(:end AS timestamptz))
				""")
			.param("code", code)
			.param("status", status)
			.param("stepNo", stepNo)
			.param("start", at(startHour))
			.param("end", completedHour == null ? null : at(completedHour).toString())
			.update();
	}

	private void lot(String code, String status, int stepNo, double startHour, double completedHour) {
		lot(code, status, stepNo, startHour, Double.valueOf(completedHour));
	}

	private void step(String lotCode, String equipmentId, int stepNo, double startHour, Integer endHour) {
		jdbc.sql("""
				INSERT INTO lot_step (lot_id, step_no, equipment_id, recipe, started_at, ended_at)
				SELECT l.id, :stepNo, e.id, 'TEST', :start, CAST(:end AS timestamptz)
				FROM lot l, equipment e WHERE l.lot_code = :lotCode AND e.equipment_code = :equipmentId
				""")
			.param("lotCode", lotCode)
			.param("equipmentId", equipmentId)
			.param("stepNo", stepNo)
			.param("start", at(startHour))
			.param("end", endHour == null ? null : at(endHour).toString())
			.update();
	}

	private OffsetDateTime at(double hour) {
		return start.plusSeconds((long) (hour * 3600)).atOffset(ZoneOffset.UTC);
	}

}
