package com.fabpulse.event.dto;

import java.time.Instant;

import com.fabpulse.equipment.domain.EquipmentStatus;
import com.fabpulse.event.domain.EquipmentEvent;
import com.fabpulse.event.domain.EventType;
import com.fabpulse.event.domain.ProcessingStatus;
import com.fasterxml.jackson.annotation.JsonRawValue;

public record EventResponse(
		String eventId,
		EventType eventType,
		EquipmentStatus reportedStatus,
		Instant occurredAt,
		Instant receivedAt,
		long sequence,
		ProcessingStatus processingStatus,
		@JsonRawValue String payload) {

	public static EventResponse from(EquipmentEvent event) {
		return new EventResponse(event.getEventId(), event.getEventType(), event.getReportedStatus(),
				event.getOccurredAt(), event.getReceivedAt(), event.getSequence(), event.getProcessingStatus(),
				event.getPayloadJson());
	}

}
