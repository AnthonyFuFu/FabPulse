package com.fabpulse.statistics.dto;

import java.time.Duration;
import java.time.Instant;

import com.fabpulse.equipment.domain.EquipmentStatus;

/** 時間軸上的一段狀態。 */
public record StatusSegment(EquipmentStatus status, Instant startedAt, Instant endedAt) {

	public Duration duration() {
		return Duration.between(startedAt, endedAt);
	}

}
