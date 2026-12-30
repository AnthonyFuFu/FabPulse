package com.fabpulse.event.dto;

import java.time.Instant;
import java.util.Map;

import com.fabpulse.equipment.domain.EquipmentStatus;
import com.fabpulse.event.domain.EventType;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** 設備送來的事件內容，與通訊方式無關；日後加入其他介面時也轉成這個格式。 */
public record EventMessage(
		@NotBlank @Size(max = 100) String eventId,
		@NotBlank @Size(max = 50) String equipmentId,
		@NotBlank @Size(max = 50) String lineId,
		@NotNull EventType eventType,
		EquipmentStatus status,
		@NotNull Instant occurredAt,
		@NotNull @PositiveOrZero Long sequence,
		Map<String, Object> data) {

}
