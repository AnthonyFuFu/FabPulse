package com.fabpulse.statistics.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.fabpulse.equipment.domain.EquipmentStatus;
import com.fabpulse.event.domain.RejectionReason;

public record DashboardResponse(
		long equipmentTotal,
		Map<EquipmentStatus, Long> statusCounts,
		long openAlarmCount,
		long acknowledgedAlarmCount,
		long lotsInProcess,
		long lotsOnHold,
		List<StatusChange> recentStatusChanges,
		MessageQuality messageQuality) {

	public record StatusChange(String equipmentId, EquipmentStatus previousStatus, EquipmentStatus newStatus,
			Instant startedAt) {

	}

	/** since 之後收到的訊息；延遲的門檻與 EVENT_DELAYED 警報相同。 */
	public record MessageQuality(Instant since, long storedCount, long delayedCount, long rejectedCount,
			List<Rejection> recentRejections) {

	}

	public record Rejection(Instant receivedAt, RejectionReason reason, String topic) {

	}

}
