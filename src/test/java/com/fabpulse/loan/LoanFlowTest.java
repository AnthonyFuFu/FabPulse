package com.fabpulse.loan;

import static com.fabpulse.support.TestEmployees.OPERATOR;
import static com.fabpulse.support.TestEmployees.signedIn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import com.fabpulse.event.dto.IncomingMessage;
import com.fabpulse.event.service.EventIngestionService;
import com.fabpulse.event.service.IngestionResult;
import com.fabpulse.support.IntegrationTest;
import com.fabpulse.support.TestDatabase;
import com.jayway.jsonpath.JsonPath;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** 設備借用從申請到歸還，以及對批次與設備統計的影響。 */
@IntegrationTest
class LoanFlowTest {

	private final Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);

	@Autowired
	private EventIngestionService ingestionService;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private MockMvc mvc;

	@BeforeEach
	@AfterEach
	void reset() {
		TestDatabase.reset(jdbc);
		jdbc.sql("UPDATE equipment SET current_status = 'IDLE'").update();
	}

	@Test
	void loanGoesThroughApprovalUseQualificationAndReturn() throws Exception {
		long id = requested("ETCH-01", "RD", 0, 5);
		act(id, "START", null).andExpect(status().isConflict());
		act(id, "APPROVE", null).andExpect(jsonPath("$.status").value("APPROVED"));
		act(id, "APPROVE", null).andExpect(status().isConflict());
		act(id, "START", null).andExpect(jsonPath("$.status").value("IN_USE"));
		act(id, "PASS", null).andExpect(status().isConflict());
		act(id, "FINISH", null).andExpect(jsonPath("$.status").value("QUALIFYING"));

		// 沒有通過要說明原因，並留在驗證中
		act(id, "FAIL", " ").andExpect(status().isBadRequest());
		act(id, "FAIL", "微粒數偏高").andExpect(jsonPath("$.status").value("QUALIFYING"));
		act(id, "PASS", null).andExpect(jsonPath("$.status").value("RETURNED"))
			.andExpect(jsonPath("$.ownerDepartment").value("蝕刻部"))
			.andExpect(jsonPath("$.borrowerDepartment").value("研發部"));

		mvc.perform(get("/api/v1/loans/" + id + "/logs"))
			.andExpect(jsonPath("$[*].action",
					contains("REQUEST", "APPROVE", "START", "FINISH", "FAIL", "PASS")))
			.andExpect(jsonPath("$[4].note").value("微粒數偏高"))
			.andExpect(jsonPath("$[4].operator").value(OPERATOR));
	}

	@Test
	void rejectsUnreasonableRequests() throws Exception {
		request("ETCH-01", "ETCH", 0, 5).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.detail", containsString("自己管理")));
		request("ETCH-01", "NOPE", 0, 5).andExpect(status().isBadRequest());
		request("NOPE-01", "RD", 0, 5).andExpect(status().isNotFound());
		request("ETCH-01", "RD", 5, 5).andExpect(status().isBadRequest());
		request("ETCH-01", "RD", -5, -1).andExpect(status().isBadRequest());
		request("ETCH-01", "RD", 0, 24 * 14 + 1).andExpect(status().isBadRequest());
		mvc.perform(get("/api/v1/loans/999999")).andExpect(status().isNotFound());
		act(999999, "APPROVE", null).andExpect(status().isNotFound());
	}

	@Test
	void approvedPeriodsOfTheSameEquipmentCannotOverlap() throws Exception {
		long first = requested("ETCH-01", "RD", 0, 5);
		long second = requested("ETCH-01", "PIE", 4, 8);
		act(first, "APPROVE", null).andExpect(status().isOk());

		act(second, "APPROVE", null).andExpect(status().isConflict());
		request("ETCH-01", "PIE", 1, 2).andExpect(status().isConflict());
		request("ETCH-01", "PIE", 5, 6).andExpect(status().isCreated());
		request("ETCH-02", "PIE", 1, 2).andExpect(status().isCreated());
	}

	@Test
	void overdueLoanStillOccupiesTheEquipment() throws Exception {
		inUse("ETCH-01", "PROCESS_DEVELOPMENT", 10, 2);

		mvc.perform(get("/api/v1/loans")).andExpect(jsonPath("$.items[0].overdue").value(true));
		request("ETCH-01", "PIE", 0, 2).andExpect(status().isConflict());
	}

	@Test
	void onlyOneOfTwoSimultaneousApprovalsSucceeds() throws Exception {
		long first = requested("ETCH-01", "RD", 0, 5);
		long second = requested("ETCH-01", "PIE", 0, 5);
		try (var executor = Executors.newFixedThreadPool(2)) {
			Callable<Integer> one = () -> act(first, "APPROVE", null).andReturn().getResponse().getStatus();
			Callable<Integer> two = () -> act(second, "APPROVE", null).andReturn().getResponse().getStatus();
			var results = executor.invokeAll(List.of(one, two));
			assertThat(results).extracting(result -> result.get()).containsExactlyInAnyOrder(200, 409);
		}
	}

	@Test
	void useStartsOnlyWhenEquipmentIsReady() throws Exception {
		long later = requested("ETCH-02", "RD", 1, 5);
		act(later, "APPROVE", null);
		act(later, "START", null).andExpect(jsonPath("$.detail").value("還沒到預定的開始時間。"));

		long id = requested("ETCH-01", "RD", 0, 5);
		act(id, "APPROVE", null);
		jdbc.sql("UPDATE equipment SET current_status = 'DOWN' WHERE equipment_code = 'ETCH-01'").update();
		act(id, "START", null).andExpect(status().isConflict());

		jdbc.sql("UPDATE equipment SET current_status = 'RUN' WHERE equipment_code = 'ETCH-01'").update();
		lotEvent("LOT_STARTED", "ETCH-01");
		act(id, "START", null).andExpect(jsonPath("$.detail", containsString("正在加工批次 LOT-1")));

		lotEvent("LOT_COMPLETED", "ETCH-01");
		act(id, "START", null).andExpect(status().isOk());
	}

	@Test
	void productionLotOnBorrowedEquipmentIsHeldUntilItIsReturned() throws Exception {
		inUse("ETCH-01", "PROCESS_DEVELOPMENT", 2, -2);
		lotEvent("LOT_STARTED", "ETCH-01");

		mvc.perform(get("/api/v1/lots/LOT-1"))
			.andExpect(jsonPath("$.status").value("HOLD"))
			.andExpect(jsonPath("$.holdMessage").value("ETCH-01 借給研發部，還沒通過驗證歸還，不能加工生產批次"));

		jdbc.sql("TRUNCATE lot, lot_step, lot_rework").update();
		jdbc.sql("UPDATE equipment_loan SET status = 'RETURNED', returned_at = now() - INTERVAL '1 hour'").update();
		lotEvent("LOT_STARTED", "ETCH-01");
		mvc.perform(get("/api/v1/lots/LOT-1")).andExpect(jsonPath("$.status").value("PROCESSING"));
	}

	@Test
	void impactCountsRemainingEquipmentAndWaitingLots() throws Exception {
		jdbc.sql("UPDATE equipment SET current_status = 'DOWN' WHERE equipment_code = 'ETCH-02'").update();
		jdbc.sql("""
				INSERT INTO lot (lot_code, status, current_step_no, started_at, last_progress_at)
				VALUES ('LOT-1', 'WAITING', 5, now(), now()), ('LOT-2', 'WAITING', 3, now(), now())
				""").update();

		mvc.perform(get("/api/v1/equipment/ETCH-01/loan-impact"))
			.andExpect(jsonPath("$.otherAvailable").value(1))
			.andExpect(jsonPath("$.lotsWaiting").value(1));
		inUse("ETCH-03", "PROCESS_DEVELOPMENT", 2, -2);
		mvc.perform(get("/api/v1/equipment/ETCH-01/loan-impact")).andExpect(jsonPath("$.otherAvailable").value(0));
	}

	@Test
	void borrowedTimeIsClassifiedByPurpose() throws Exception {
		history("RUN", 10, 6);
		history("DOWN", 6, 4);
		history("IDLE", 4, null);
		inUse("ETCH-01", "PROCESS_DEVELOPMENT", 7, 5);
		jdbc.sql("UPDATE equipment_loan SET status = 'RETURNED', returned_at = :at")
			.param("at", hoursAgo(5).atOffset(ZoneOffset.UTC)).update();
		inUse("ETCH-01", "PREVENTIVE_MAINTENANCE", 5, 1);
		jdbc.sql("UPDATE equipment_loan SET status = 'RETURNED', returned_at = :at WHERE status = 'IN_USE'")
			.param("at", hoursAgo(3).atOffset(ZoneOffset.UTC)).update();

		// 運轉 4 小時中的 1 小時是工程時間；停機 2 小時中，後 1 小時加上待機的 1 小時是計畫保養
		mvc.perform(get(URI.create("/api/v1/equipment/ETCH-01/metrics?from=" + hoursAgo(10) + "&to=" + hoursAgo(1))))
			.andExpect(jsonPath("$.e10.productiveSeconds").value(3 * 3600))
			.andExpect(jsonPath("$.e10.engineeringSeconds").value(3600))
			.andExpect(jsonPath("$.e10.unscheduledDownSeconds").value(3600))
			.andExpect(jsonPath("$.e10.scheduledDownSeconds").value(2 * 3600))
			.andExpect(jsonPath("$.e10.standbySeconds").value(2 * 3600))
			.andExpect(jsonPath("$.e10.unknownSeconds").value(0));
		mvc.perform(get(URI.create("/api/v1/loan-usage?from=" + hoursAgo(10) + "&to=" + hoursAgo(4))))
			.andExpect(jsonPath("$.equipmentSeconds").value(16 * 6 * 3600))
			.andExpect(jsonPath("$.engineeringSeconds").value(2 * 3600))
			.andExpect(jsonPath("$.maintenanceSeconds").value(3600))
			.andExpect(jsonPath("$.departments[0].loanCount").value(2));
	}

	@Test
	void listsDepartmentsWithTheirEquipmentAndFiltersLoans() throws Exception {
		mvc.perform(get("/api/v1/departments"))
			.andExpect(jsonPath("$.length()").value(7))
			.andExpect(jsonPath("$[?(@.code == 'ETCH')].equipmentIds[*]", contains("ETCH-01", "ETCH-02", "ETCH-03")))
			.andExpect(jsonPath("$[?(@.code == 'RD')].equipmentIds[0]").isEmpty());

		requested("ETCH-01", "RD", 0, 5);
		requested("LITHO-01", "PIE", 0, 5);
		inUse("CVD-01", "PROCESS_DEVELOPMENT", 2, -2);
		mvc.perform(get("/api/v1/loans")).andExpect(jsonPath("$.items[0].equipmentId").value("CVD-01"));
		mvc.perform(get("/api/v1/loans").param("status", "REQUESTED").param("departmentCode", "PIE"))
			.andExpect(jsonPath("$.items[*].equipmentId", contains("LITHO-01")));
		mvc.perform(get("/api/v1/loans").param("equipmentId", "ETCH-01"))
			.andExpect(jsonPath("$.totalItems").value(1));
	}

	private long requested(String equipmentId, String department, int startHour, int endHour) throws Exception {
		String body = request(equipmentId, department, startHour, endHour).andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString();
		return JsonPath.<Integer>read(body, "$.id");
	}

	private ResultActions request(String equipmentId, String department, int startHour, int endHour) throws Exception {
		return mvc.perform(post("/api/v1/loans").with(signedIn()).contentType(MediaType.APPLICATION_JSON).content("""
				{"equipmentId":"%s","departmentCode":"%s","purpose":"PROCESS_DEVELOPMENT","reason":"蝕刻實驗",
				 "plannedStart":"%s","plannedEnd":"%s"}
				""".formatted(equipmentId, department, hoursAgo(-startHour), hoursAgo(-endHour))));
	}

	private ResultActions act(long id, String action, String note) throws Exception {
		String noteField = note == null ? "" : ",\"note\":\"" + note + "\"";
		return mvc.perform(post("/api/v1/loans/" + id + "/actions").with(signedIn()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"action\":\"%s\"%s}".formatted(action, noteField)));
	}

	private void inUse(String equipmentId, String purpose, int startedHoursAgo, int endHoursAgo) {
		jdbc.sql("""
				INSERT INTO equipment_loan (equipment_id, department_code, purpose, reason, planned_start, planned_end, status, started_at)
				SELECT id, 'RD', :purpose, '實驗', :start, :end, 'IN_USE', :start FROM equipment WHERE equipment_code = :equipmentId
				""")
			.param("equipmentId", equipmentId)
			.param("purpose", purpose)
			.param("start", hoursAgo(startedHoursAgo).atOffset(ZoneOffset.UTC))
			.param("end", hoursAgo(endHoursAgo).atOffset(ZoneOffset.UTC))
			.update();
	}

	private void history(String status, int startHoursAgo, Integer endHoursAgo) {
		jdbc.sql("""
				INSERT INTO equipment_status_history (equipment_id, previous_status, new_status, started_at, ended_at)
				SELECT id, 'UNKNOWN', :status, :start, CAST(:end AS timestamptz) FROM equipment WHERE equipment_code = 'ETCH-01'
				""")
			.param("status", status)
			.param("start", hoursAgo(startHoursAgo).atOffset(ZoneOffset.UTC))
			.param("end", endHoursAgo == null ? null : hoursAgo(endHoursAgo).toString())
			.update();
	}

	private void lotEvent(String type, String equipmentId) {
		Instant at = Instant.now();
		String payload = """
				{"eventId":"%s","equipmentId":"%s","lineId":"LINE-01","eventType":"%s","status":"RUN","occurredAt":"%s",
				 "sequence":%d,"data":{"lotId":"LOT-1","stepNo":5,"recipe":"ETCH-STI"}}
				""".formatted(UUID.randomUUID(), equipmentId, type, at, at.toEpochMilli());
		assertThat(ingestionService.ingest(new IncomingMessage("test", "LINE-01", equipmentId,
				payload.getBytes(StandardCharsets.UTF_8), at))).isEqualTo(IngestionResult.STORED);
	}

	private Instant hoursAgo(int hours) {
		return now.minus(Duration.ofHours(hours));
	}

}
