package com.fabpulse.equipment.dto;

import java.time.Instant;

import com.fabpulse.equipment.domain.Equipment;
import com.fabpulse.equipment.domain.EquipmentStatus;

public record EquipmentResponse(
		String equipmentId,
		String name,
		String lineId,
		String location,
		EquipmentStatus currentStatus,
		Instant lastEventAt,
		Instant lastReceivedAt) {

	public static EquipmentResponse from(Equipment equipment) {
		return new EquipmentResponse(equipment.getEquipmentCode(), equipment.getName(), equipment.getLineId(),
				equipment.getLocation(), equipment.getCurrentStatus(), equipment.getLastEventAt(),
				equipment.getLastReceivedAt());
	}

}
