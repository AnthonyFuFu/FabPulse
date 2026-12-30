package com.fabpulse.equipment.controller;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fabpulse.support.IntegrationTest;
import com.fabpulse.support.TestDatabase;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
class EquipmentApiTest {

	private static final String URL = "/api/v1/equipment";

	@Autowired
	private MockMvc mvc;

	@BeforeEach
	void clearDemoData(@Autowired JdbcClient jdbc) {
		TestDatabase.reset(jdbc);
	}

	@Test
	void listsSeededEquipmentInPages() throws Exception {
		mvc.perform(get(URL).param("size", "3").param("page", "1"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[*].equipmentId", contains("CVD-02", "ETCH-01", "ETCH-02")))
			.andExpect(jsonPath("$.totalItems").value(16))
			.andExpect(jsonPath("$.totalPages").value(6));
	}

	@Test
	void combinesFilters() throws Exception {
		mvc.perform(get(URL).param("lineId", "LINE-02").param("keyword", "etch").param("status", "UNKNOWN"))
			.andExpect(jsonPath("$.items[*].equipmentId", contains("ETCH-02")));
		mvc.perform(get(URL).param("keyword", "蝕刻").param("sort", "equipmentCode,desc"))
			.andExpect(jsonPath("$.items[*].equipmentId", contains("ETCH-04", "ETCH-03", "ETCH-02", "ETCH-01")));
		mvc.perform(get(URL).param("status", "DOWN")).andExpect(jsonPath("$.items", hasSize(0)));
	}

	@Test
	void treatsWildcardsInKeywordAsText() throws Exception {
		mvc.perform(get(URL).param("keyword", "%")).andExpect(jsonPath("$.items", hasSize(0)));
		mvc.perform(get(URL).param("keyword", "_")).andExpect(jsonPath("$.items", hasSize(0)));
	}

	@ParameterizedTest
	@CsvSource({ "status,BROKEN", "size,0", "size,101", "page,-1", "sort,'payload,asc'", "sort,name" })
	void rejectsInvalidQuery(String field, String value) throws Exception {
		mvc.perform(get(URL).param(field, value))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[*].field", contains(field)))
			.andExpect(content().string(not(containsString("com.fabpulse"))));
	}

	@Test
	void returnsSingleEquipmentOrNotFound() throws Exception {
		mvc.perform(get(URL + "/ETCH-01"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.lineId").value("LINE-01"))
			.andExpect(jsonPath("$.currentStatus").value("UNKNOWN"));
		mvc.perform(get(URL + "/NOPE-01"))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.detail").value("找不到設備 NOPE-01"));
		mvc.perform(get(URL + "/NOPE-01/events")).andExpect(status().isNotFound());
	}

}
