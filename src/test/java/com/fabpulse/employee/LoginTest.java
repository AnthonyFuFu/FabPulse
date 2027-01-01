package com.fabpulse.employee;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fabpulse.support.IntegrationTest;
import com.fabpulse.support.TestDatabase;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** 員工登入、需要登入的操作與站點聯絡人。 */
@IntegrationTest
class LoginTest {

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcClient jdbc;

	@AfterEach
	void reset() {
		TestDatabase.reset(jdbc);
	}

	@Test
	void signedInNameIsRecordedUntilLogout() throws Exception {
		TestDatabase.reset(jdbc);
		MockHttpSession session = new MockHttpSession();
		String before = session.getId();

		login(session, "e101", "123456").andExpect(status().isOk())
			.andExpect(jsonPath("$.employee.employeeId").value("E101"))
			.andExpect(jsonPath("$.employee.name").value("陳柏翰"));
		assertThat(session.getId()).isNotEqualTo(before);
		mvc.perform(get("/api/v1/session").session(session)).andExpect(jsonPath("$.employee.employeeId").value("E101"));

		// 請求裡自己填的人員不會採用
		release(session, "{\"lotId\":\"登入測試\",\"releasedBy\":\"別人\"}").andExpect(status().isCreated())
			.andExpect(jsonPath("$.releasedBy").value("E101 陳柏翰"));

		mvc.perform(post("/api/v1/session/logout").session(session)).andExpect(status().isNoContent());
		assertThat(session.isInvalid()).isTrue();
	}

	@Test
	void wrongPasswordAndUnknownEmployeeLookTheSame() throws Exception {
		for (String employeeId : new String[] { "E101", "E999" }) {
			login(new MockHttpSession(), employeeId, "wrong").andExpect(status().isUnauthorized())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.detail").value("員工編號或密碼不正確。"));
		}
		login(new MockHttpSession(), " ", "").andExpect(status().isBadRequest());
	}

	@ParameterizedTest
	@ValueSource(strings = { "/api/v1/alarms/1/acknowledge", "/api/v1/alarms/1/resolve", "/api/v1/lots",
			"/api/v1/lots/LOT-1/dispose", "/api/v1/materials/PR-1/block", "/api/v1/loans", "/api/v1/loans/1/actions" })
	void changesRequireLogin(String path) throws Exception {
		mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isUnauthorized())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.detail").value("請先登入再操作。"));
	}

	@Test
	void viewingDoesNotRequireLogin() throws Exception {
		mvc.perform(get("/api/v1/session")).andExpect(status().isOk()).andExpect(jsonPath("$.employee").isEmpty());
		mvc.perform(get("/api/v1/alarms")).andExpect(status().isOk());
	}

	@Test
	void everyStationHasALeadAndSomeoneOnDuty() throws Exception {
		mvc.perform(get("/api/v1/stations"))
			.andExpect(jsonPath("$.shift.endsAt").exists())
			.andExpect(jsonPath("$.stations.length()").value(8))
			.andExpect(jsonPath("$.stations[0].code").value("WET"))
			.andExpect(jsonPath("$.stations[0].steps[*].stepNo", hasItem(10)))
			.andExpect(jsonPath("$.stations[0].equipmentIds[0]").value("WET-01"))
			.andExpect(jsonPath("$.stations[0].contacts[0].lead").value(true))
			.andExpect(jsonPath("$.stations[0].contacts[0].onDuty").value(false))
			.andExpect(jsonPath("$.stations[0].contacts[?(@.onDuty)].team", not(empty())))
			.andExpect(content().string(not(containsString("$2y$"))));
	}

	private ResultActions login(MockHttpSession session, String employeeId, String password) throws Exception {
		return mvc.perform(post("/api/v1/session/login").session(session)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"employeeId\":\"%s\",\"password\":\"%s\"}".formatted(employeeId, password)));
	}

	private ResultActions release(MockHttpSession session, String body) throws Exception {
		return mvc.perform(post("/api/v1/lots").session(session).contentType(MediaType.APPLICATION_JSON).content(body));
	}

}
