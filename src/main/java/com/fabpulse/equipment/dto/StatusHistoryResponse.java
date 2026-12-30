package com.fabpulse.equipment.dto;

import java.time.Instant;

import com.fabpulse.equipment.domain.EquipmentStatus;
import com.fabpulse.equipment.domain.EquipmentStatusHistory;

/** endedAt 是 null 代表目前仍是這個狀態。 */
public record StatusHistoryResponse(EquipmentStatus previousStatus, EquipmentStatus newStatus, Instant startedAt,
		Instant endedAt) {

	public static StatusHistoryResponse from(EquipmentStatusHistory history) {
		return new StatusHistoryResponse(history.getPreviousStatus(), history.getNewStatus(), history.getStartedAt(),
				history.getEndedAt());
	}

}
