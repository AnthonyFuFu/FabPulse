package com.fabpulse.monitoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Arrays;

import com.fabpulse.event.service.EventIngestionService;
import com.fabpulse.support.IntegrationTest;
import com.fabpulse.support.TestDatabase;
import com.fabpulse.support.TestEvents;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

/** Prometheus 讀到的指標名稱與數值；Grafana 儀表板依賴這些名稱。 */
@IntegrationTest
class MetricsTest {

	@Autowired
	private MockMvc mvc;

	@Autowired
	private EventIngestionService ingestionService;

	@Autowired
	private CurrentStateMetrics currentState;

	@Autowired
	private JdbcClient jdbc;

	@BeforeEach
	@AfterEach
	void reset() {
		TestDatabase.reset(jdbc);
	}

	@Test
	void countsProcessedAndRejectedMessages() throws Exception {
		String before = scrape();

		var event = TestEvents.heartbeat("ETCH-01", "DOWN", Instant.now().minusSeconds(2), 1);
		ingestionService.ingest(event);
		ingestionService.ingest(event);
		ingestionService.ingest(TestEvents.message("ETCH-01", "not json"));
		currentState.refresh();

		String after = scrape();
		assertIncreasedByOne(before, after, "fabpulse_equipment_events_processed_total", "result=\"STORED\"");
		assertIncreasedByOne(before, after, "fabpulse_equipment_events_processed_total", "result=\"DUPLICATE\"");
		assertIncreasedByOne(before, after, "fabpulse_mqtt_messages_rejected_total", "reason=\"INVALID_JSON\"");
		assertIncreasedByOne(before, after, "fabpulse_equipment_status_changes_total", "status=\"DOWN\"");
		assertIncreasedByOne(before, after, "fabpulse_alarms_raised_total", "type=\"EQUIPMENT_DOWN\"");
		assertIncreasedByOne(before, after, "fabpulse_event_delivery_lag_seconds_count", "");
		assertThat(value(after, "fabpulse_event_processing_duration_seconds_count", "")
				- value(before, "fabpulse_event_processing_duration_seconds_count", "")).isEqualTo(3);
		assertThat(value(after, "fabpulse_equipment_current_state", "status=\"DOWN\"")).isEqualTo(1);
		assertThat(value(after, "fabpulse_equipment_current_state", "status=\"UNKNOWN\"")).isEqualTo(15);
		assertThat(value(after, "fabpulse_open_alarms", "status=\"OPEN\",type=\"EQUIPMENT_DOWN\"")).isEqualTo(1);
	}

	@Test
	void exposesPlatformMetricsWithoutEquipmentIds() throws Exception {
		mvc.perform(get("/api/v1/equipment/ETCH-01")).andExpect(status().isOk());

		String metrics = scrape();

		assertThat(metrics).contains("fabpulse_mqtt_connected", "fabpulse_mqtt_messages_received_total",
				"fabpulse_stream_connections", "fabpulse_event_database_errors_total", "http_server_requests_seconds_bucket",
				"jvm_memory_used_bytes", "hikaricp_connections_active", "application=\"fabpulse\"");
		assertThat(metrics).doesNotContain("ETCH-01");
	}

	private String scrape() throws Exception {
		return mvc.perform(get("/actuator/prometheus"))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();
	}

	private static void assertIncreasedByOne(String before, String after, String name, String labels) {
		assertThat(value(after, name, labels) - value(before, name, labels)).as(name + labels).isEqualTo(1);
	}

	private static double value(String metrics, String name, String labels) {
		return Arrays.stream(metrics.split("\n"))
			.filter(line -> line.startsWith(name + "{") && line.contains(labels))
			.map(line -> line.substring(line.lastIndexOf(' ') + 1))
			.mapToDouble(Double::parseDouble)
			.findFirst()
			.orElseThrow(() -> new AssertionError("找不到指標 " + name + " " + labels));
	}

}
