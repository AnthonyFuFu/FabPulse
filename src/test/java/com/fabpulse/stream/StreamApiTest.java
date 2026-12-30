package com.fabpulse.stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

import com.fabpulse.event.service.EventIngestionService;
import com.fabpulse.support.IntegrationTest;
import com.fabpulse.support.TestDatabase;
import com.fabpulse.support.TestEvents;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@IntegrationTest
class StreamApiTest {

	@Autowired
	private MockMvc mvc;

	@Autowired
	private EventIngestionService ingestionService;

	@Autowired
	private StreamService streamService;

	@Autowired
	private TransactionTemplate transaction;

	@Autowired
	private JdbcClient jdbc;

	@BeforeEach
	@AfterEach
	void reset() {
		streamService.closeAll();
		TestDatabase.reset(jdbc);
	}

	@Test
	void pushesStatusAndAlarmChanges() throws Exception {
		MockHttpServletResponse stream = open();

		ingestionService.ingest(TestEvents.heartbeat("ETCH-01", "DOWN", Instant.now(), 1));

		awaitContent(stream, "event:alarm", "\"alarmType\":\"EQUIPMENT_DOWN\"", "\"status\":\"OPEN\"");
		awaitContent(stream, "event:equipment-status", "\"equipmentId\":\"ETCH-01\"", "\"newStatus\":\"DOWN\"");
	}

	@Test
	void changesThatAreRolledBackAreNotPushed() throws Exception {
		MockHttpServletResponse stream = open();

		transaction.executeWithoutResult(status -> {
			ingestionService.ingest(TestEvents.heartbeat("ETCH-01", "DOWN", Instant.now(), 1));
			status.setRollbackOnly();
		});
		ingestionService.ingest(TestEvents.heartbeat("CVD-01", "RUN", Instant.now(), 1));

		awaitContent(stream, "\"equipmentId\":\"CVD-01\"");
		assertThat(stream.getContentAsString()).doesNotContain("ETCH-01");
	}

	@Test
	void refusesTooManyConnectionsAndReleasesClosedOnes() {
		var registry = new SimpleMeterRegistry();
		var limited = new StreamService(new StreamProperties(Duration.ofMillis(50), 1), registry);
		limited.connect();
		assertThat(registry.get("fabpulse.stream.connections").gauge().value()).isEqualTo(1);
		assertThatThrownBy(limited::connect).isInstanceOf(ResponseStatusException.class);

		limited.closeAll();

		await().untilAsserted(
				() -> assertThat(registry.get("fabpulse.stream.connections").gauge().value()).isZero());
	}

	private MockHttpServletResponse open() throws Exception {
		MockHttpServletResponse response = mvc.perform(get("/api/v1/stream"))
			.andExpect(status().isOk())
			.andExpect(request().asyncStarted())
			.andExpect(header().string("X-Accel-Buffering", "no"))
			.andReturn()
			.getResponse();
		awaitContent(response, "event:connected");
		return response;
	}

	private static void awaitContent(MockHttpServletResponse response, String... parts) {
		await().untilAsserted(() -> assertThat(response.getContentAsString(StandardCharsets.UTF_8)).contains(parts));
	}

}
