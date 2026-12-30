package com.fabpulse.support;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import com.fabpulse.event.dto.IncomingMessage;

/** 測試用的設備訊息。 */
public final class TestEvents {

	private TestEvents() {
	}

	public static IncomingMessage heartbeat(String equipmentId, String status, Instant occurredAt, long sequence) {
		return message(equipmentId, """
				{"eventId":"%s","equipmentId":"%s","lineId":"LINE-01","eventType":"HEARTBEAT","status":"%s",
				 "occurredAt":"%s","sequence":%d}
				""".formatted(UUID.randomUUID(), equipmentId, status, occurredAt, sequence));
	}

	public static IncomingMessage message(String equipmentId, String payload) {
		return new IncomingMessage("test", "LINE-01", equipmentId, payload.getBytes(StandardCharsets.UTF_8),
				Instant.now());
	}

}
