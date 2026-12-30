package com.fabpulse.event.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fabpulse.support.IntegrationTest;
import com.fabpulse.support.TestDatabase;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

@IntegrationTest
class EventCleanerTest {

	@Autowired
	private EventCleaner cleaner;

	@Autowired
	private JdbcClient jdbc;

	@BeforeEach
	@AfterEach
	void reset() {
		TestDatabase.reset(jdbc);
	}

	@Test
	void deletesOnlyExpiredPeriodicEventsAndRejectedMessages() {
		insertEvent("old-heartbeat", "HEARTBEAT", 15);
		insertEvent("old-metric", "METRIC_REPORTED", 15);
		insertEvent("old-status", "STATUS_CHANGED", 15);
		insertEvent("old-alarm", "ALARM_RAISED", 15);
		insertEvent("recent-heartbeat", "HEARTBEAT", 13);
		insertRejected("old", 15);
		insertRejected("recent", 13);

		cleaner.deleteExpired();

		assertThat(jdbc.sql("SELECT event_id FROM equipment_event").query(String.class).list())
			.containsExactlyInAnyOrder("old-status", "old-alarm", "recent-heartbeat");
		assertThat(jdbc.sql("SELECT topic FROM rejected_message").query(String.class).list()).containsExactly("recent");
	}

	private void insertEvent(String eventId, String type, int daysAgo) {
		jdbc.sql("""
				INSERT INTO equipment_event (event_id, equipment_id, line_id, event_type, occurred_at, received_at, sequence, payload_json)
				SELECT ?, id, line_id, ?, now() - ? * INTERVAL '1 day', now() - ? * INTERVAL '1 day', 1, '{}'
				FROM equipment WHERE equipment_code = 'ETCH-01'
				""").params(eventId, type, daysAgo, daysAgo).update();
	}

	private void insertRejected(String topic, int daysAgo) {
		jdbc.sql("""
				INSERT INTO rejected_message (topic, payload, reason, detail, received_at)
				VALUES (?, 'x', 'INVALID_JSON', 'x', now() - ? * INTERVAL '1 day')
				""").params(topic, daysAgo).update();
	}

}
