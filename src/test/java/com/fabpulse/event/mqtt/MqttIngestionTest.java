package com.fabpulse.event.mqtt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fabpulse.event.domain.EquipmentEvent;
import com.fabpulse.event.domain.RejectionReason;
import com.fabpulse.event.domain.RejectedMessage;
import com.fabpulse.event.repository.EquipmentEventRepository;
import com.fabpulse.event.repository.RejectedMessageRepository;
import com.fabpulse.event.service.EventIngestionService;
import com.fabpulse.support.IntegrationTest;
import com.fabpulse.support.TestDatabase;
import com.hivemq.client.mqtt.datatypes.MqttQos;
import com.hivemq.client.mqtt.mqtt5.Mqtt5BlockingClient;
import com.hivemq.client.mqtt.mqtt5.Mqtt5Client;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;

@IntegrationTest
class MqttIngestionTest {

	private static final String TOPIC = "fabpulse/line/LINE-01/equipment/ETCH-01/events";

	private static final Duration TIMEOUT = Duration.ofSeconds(40);

	@Autowired
	private GenericContainer<?> mosquitto;

	@Autowired
	private MqttEventSubscriber subscriber;

	@MockitoSpyBean
	private EventIngestionService ingestionService;

	@Autowired
	private EquipmentEventRepository eventRepository;

	@Autowired
	private RejectedMessageRepository rejectedMessageRepository;

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcClient jdbc;

	private Mqtt5BlockingClient device;

	@BeforeEach
	void connect() {
		TestDatabase.reset(jdbc);
		await().atMost(TIMEOUT).until(subscriber::isConnected);
		device = connectDevice();
	}

	@AfterEach
	void disconnect() {
		if (device.getState().isConnected()) {
			device.disconnect();
		}
	}

	@Test
	void storesEventAndExposesItThroughApi() throws Exception {
		Instant occurredAt = Instant.now().minusSeconds(600);
		publish(TOPIC, event("evt-api", occurredAt));
		awaitStored("evt-api");

		mvc.perform(get("/api/v1/equipment/ETCH-01/events"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].eventId").value("evt-api"))
			.andExpect(jsonPath("$.items[0].reportedStatus").value("DOWN"))
			.andExpect(jsonPath("$.items[0].payload.data.temperature").value(68.2));
		EquipmentEvent stored = eventRepository.findAll().getFirst();
		assertThat(Duration.between(stored.getOccurredAt(), stored.getReceivedAt())).isGreaterThan(Duration.ofMinutes(9));
	}

	@Test
	void storesDuplicateEventOnce() {
		String payload = event("evt-dup", Instant.now());
		publish(TOPIC, payload);
		publish(TOPIC, payload);
		publish(TOPIC, event("evt-after", Instant.now()));

		awaitStored("evt-after");
		assertThat(eventRepository.findAll()).extracting(EquipmentEvent::getEventId)
			.containsExactlyInAnyOrder("evt-dup", "evt-after");
		assertThat(rejectedMessageRepository.count()).isZero();
	}

	@Test
	void keepsInvalidMessagesAndContinues() {
		publish(TOPIC, "broken\0json");
		publish(TOPIC, "{}");
		publish(TOPIC, event("evt-mismatch", Instant.now()).replace("ETCH-01", "CVD-01"));
		publish("fabpulse/line/LINE-01/equipment/NOPE/events", event("evt-nope", Instant.now()).replace("ETCH-01", "NOPE"));
		publish(TOPIC, event("evt-nul", Instant.now()).replace("VACUUM_LOW", "\\u0000"));
		publish(TOPIC, event("evt-valid", Instant.now()));

		awaitStored("evt-valid");
		assertThat(eventRepository.count()).isEqualTo(1);
		assertThat(rejectedMessageRepository.findAll()).extracting(RejectedMessage::getReason)
			.containsExactlyInAnyOrder(RejectionReason.INVALID_JSON, RejectionReason.INVALID_FIELD,
					RejectionReason.TOPIC_MISMATCH, RejectionReason.UNKNOWN_EQUIPMENT,
					RejectionReason.UNSTORABLE_CONTENT);
	}

	@Test
	void retriesUntilDatabaseRecovers() {
		var outage = new DataAccessResourceFailureException("database is down");
		doThrow(outage, outage).doCallRealMethod().when(ingestionService).ingest(any());

		publish(TOPIC, event("evt-retry", Instant.now()));

		awaitStored("evt-retry");
		verify(ingestionService, times(3)).ingest(any());
	}

	@Test
	void receivesMessagesSentWhileBackendWasDown() {
		subscriber.stop();
		List<String> ids = List.of("evt-offline-1", "evt-offline-2", "evt-offline-3");
		ids.forEach(id -> publish(TOPIC, event(id, Instant.now())));

		subscriber.start();

		ids.forEach(this::awaitStored);
	}

	@Test
	void reconnectsAfterBrokerRestart() {
		mosquitto.getDockerClient().stopContainerCmd(mosquitto.getContainerId()).exec();
		await().atMost(TIMEOUT).until(() -> !subscriber.isConnected());

		mosquitto.getDockerClient().startContainerCmd(mosquitto.getContainerId()).exec();
		await().atMost(TIMEOUT).until(subscriber::isConnected);

		await().atMost(TIMEOUT).ignoreExceptions().until(() -> (device = connectDevice()).getState().isConnected());
		publish(TOPIC, event("evt-reconnected", Instant.now()));
		awaitStored("evt-reconnected");
	}

	private Mqtt5BlockingClient connectDevice() {
		var client = Mqtt5Client.builder()
			.identifier("test-" + UUID.randomUUID())
			.serverHost(mosquitto.getHost())
			.serverPort(mosquitto.getMappedPort(1883))
			.buildBlocking();
		client.connect();
		return client;
	}

	private void publish(String topic, String payload) {
		device.publishWith()
			.topic(topic)
			.qos(MqttQos.AT_LEAST_ONCE)
			.payload(payload.getBytes(StandardCharsets.UTF_8))
			.send();
	}

	private void awaitStored(String eventId) {
		await().atMost(TIMEOUT).until(() -> eventRepository.existsByEventId(eventId));
	}

	private static String event(String eventId, Instant occurredAt) {
		return """
				{"eventId":"%s","equipmentId":"ETCH-01","lineId":"LINE-01","eventType":"STATUS_CHANGED",
				 "status":"DOWN","occurredAt":"%s","sequence":%d,
				 "data":{"alarmCode":"VACUUM_LOW","temperature":68.2}}""".formatted(eventId, occurredAt,
				occurredAt.toEpochMilli());
	}

}
