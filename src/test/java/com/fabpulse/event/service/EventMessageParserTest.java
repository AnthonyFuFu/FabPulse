package com.fabpulse.event.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

import com.fabpulse.equipment.domain.EquipmentStatus;
import com.fabpulse.event.domain.EventType;
import com.fabpulse.event.domain.RejectionReason;
import com.fabpulse.event.dto.IncomingMessage;

import jakarta.validation.Validation;
import jakarta.validation.Validator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.cfg.EnumFeature;
import tools.jackson.databind.json.JsonMapper;

class EventMessageParserTest {

	private static final Instant RECEIVED_AT = Instant.parse("2026-05-15T10:15:31Z");

	private static final String VALID = """
			{"eventId":"evt-1","equipmentId":"ETCH-01","lineId":"LINE-01","eventType":"STATUS_CHANGED",
			 "status":"DOWN","occurredAt":"2026-05-15T10:15:30Z","sequence":1052,
			 "data":{"alarmCode":"VACUUM_LOW","temperature":68.2}}""";

	private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

	private final EventMessageParser parser = new EventMessageParser(
			JsonMapper.builder().enable(EnumFeature.FAIL_ON_NUMBERS_FOR_ENUMS).build(), validator,
			new EventProperties(Duration.ofMinutes(5), Duration.ofDays(14)));

	@Test
	void readsSpecificationExample() {
		var message = parser.parse(incoming(VALID));

		assertThat(message.eventType()).isEqualTo(EventType.STATUS_CHANGED);
		assertThat(message.status()).isEqualTo(EquipmentStatus.DOWN);
		assertThat(message.occurredAt()).isEqualTo("2026-05-15T10:15:30Z");
		assertThat(message.sequence()).isEqualTo(1052);
		assertThat(message.data()).containsEntry("alarmCode", "VACUUM_LOW");
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "not json", "{\"eventId\":", "null" })
	void rejectsInvalidJson(String payload) {
		assertThat(rejectionOf(payload)).isEqualTo(RejectionReason.INVALID_JSON);
	}

	@Test
	void rejectsTextThatIsNotUtf8() {
		var incoming = new IncomingMessage("topic", "LINE-01", "ETCH-01", new byte[] { (byte) 0xC3, 0x28 }, RECEIVED_AT);

		assertThat(catchThrowableOfType(RejectedMessageException.class, () -> parser.parse(incoming)).reason())
			.isEqualTo(RejectionReason.INVALID_JSON);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			"eventId":"evt-1"                   | "eventId":" "
			"eventId":"evt-1",                  | ''
			"eventType":"STATUS_CHANGED"        | "eventType":"EXPLODED"
			"status":"DOWN"                     | "status":"BROKEN"
			"status":"DOWN"                     | "status":1
			"status":"DOWN"                     | "status":"UNKNOWN"
			"status":"DOWN",                    | ''
			"occurredAt":"2026-05-15T10:15:30Z" | "occurredAt":"yesterday"
			"occurredAt":"2026-05-15T10:15:30Z" | "occurredAt":"2026-05-15T10:20:32Z"
			"sequence":1052                     | "sequence":-1
			"sequence":1052                     | "sequence":null
			""")
	void rejectsInvalidField(String original, String replacement) {
		assertThat(VALID).contains(original);
		assertThat(rejectionOf(VALID.replace(original, replacement))).isEqualTo(RejectionReason.INVALID_FIELD);
	}

	@Test
	void rejectsContentThatDisagreesWithTopic() {
		assertThat(rejectionOf(VALID.replace("ETCH-01", "ETCH-02"))).isEqualTo(RejectionReason.TOPIC_MISMATCH);
		assertThat(rejectionOf(VALID.replace("LINE-01", "LINE-02"))).isEqualTo(RejectionReason.TOPIC_MISMATCH);
	}

	private RejectionReason rejectionOf(String payload) {
		return catchThrowableOfType(RejectedMessageException.class, () -> parser.parse(incoming(payload))).reason();
	}

	private static IncomingMessage incoming(String payload) {
		return new IncomingMessage("topic", "LINE-01", "ETCH-01", payload.getBytes(StandardCharsets.UTF_8), RECEIVED_AT);
	}

}
