package com.fabpulse.event.service;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;

import com.fabpulse.equipment.domain.EquipmentStatus;
import com.fabpulse.event.domain.EventType;
import com.fabpulse.event.domain.RejectionReason;
import com.fabpulse.event.dto.EventMessage;
import com.fabpulse.event.dto.IncomingMessage;
import com.fabpulse.lot.dto.LotReport;

import jakarta.validation.Validator;

import tools.jackson.core.JacksonException;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Component;

/** 把收到的內容轉成事件，並檢查不需要查資料庫的規則。 */
@Component
class EventMessageParser {

	private final JsonMapper jsonMapper;

	private final Validator validator;

	private final EventProperties properties;

	EventMessageParser(JsonMapper jsonMapper, Validator validator, EventProperties properties) {
		this.jsonMapper = jsonMapper;
		this.validator = validator;
		this.properties = properties;
	}

	EventMessage parse(IncomingMessage incoming) {
		EventMessage message = read(incoming.payload());
		checkFields(message);
		if (!message.lineId().equals(incoming.lineId()) || !message.equipmentId().equals(incoming.equipmentId())) {
			throw new RejectedMessageException(RejectionReason.TOPIC_MISMATCH,
					"內容為 %s/%s，與 topic 不一致".formatted(message.lineId(), message.equipmentId()));
		}
		if (message.occurredAt().isAfter(incoming.receivedAt().plus(properties.maxClockSkew()))) {
			throw invalidField("occurredAt 晚於伺服器時間：" + message.occurredAt());
		}
		return message;
	}

	private EventMessage read(byte[] payload) {
		EventMessage message;
		try {
			String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(payload)).toString();
			if (json.isBlank()) {
				throw new RejectedMessageException(RejectionReason.INVALID_JSON, "內容是空的");
			}
			message = jsonMapper.readValue(json, EventMessage.class);
		}
		catch (CharacterCodingException exception) {
			throw new RejectedMessageException(RejectionReason.INVALID_JSON, "內容不是 UTF-8 文字");
		}
		catch (StreamReadException exception) {
			throw new RejectedMessageException(RejectionReason.INVALID_JSON, exception.getOriginalMessage());
		}
		catch (DatabindException exception) {
			throw invalidField(describePath(exception) + " " + exception.getOriginalMessage());
		}
		catch (JacksonException exception) {
			throw new RejectedMessageException(RejectionReason.INVALID_JSON, exception.getOriginalMessage());
		}
		if (message == null) {
			throw new RejectedMessageException(RejectionReason.INVALID_JSON, "內容是 null");
		}
		return message;
	}

	private void checkFields(EventMessage message) {
		String violations = validator.validate(message)
			.stream()
			.map(violation -> violation.getPropertyPath() + " " + violation.getMessage())
			.sorted()
			.collect(Collectors.joining("; "));
		if (!violations.isEmpty()) {
			throw invalidField(violations);
		}
		if (message.status() == EquipmentStatus.UNKNOWN) {
			throw invalidField("status UNKNOWN 只能由系統判定");
		}
		if (message.eventType() == EventType.STATUS_CHANGED && message.status() == null) {
			throw invalidField("STATUS_CHANGED 必須包含 status");
		}
		boolean aboutLot = message.eventType() == EventType.LOT_STARTED || message.eventType() == EventType.LOT_COMPLETED;
		if (aboutLot && LotReport.from(message.data()).isEmpty()) {
			throw invalidField(message.eventType() + " 的 data 必須包含 lotId、stepNo、recipe");
		}
	}

	private static String describePath(DatabindException exception) {
		return exception.getPath().stream().map(reference -> reference.getPropertyName()).collect(Collectors.joining("."));
	}

	private static RejectedMessageException invalidField(String detail) {
		return new RejectedMessageException(RejectionReason.INVALID_FIELD, detail);
	}

}
