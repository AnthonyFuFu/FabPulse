package com.fabpulse.alarm.dto;

import java.time.Instant;

import com.fabpulse.alarm.domain.Alarm;
import com.fabpulse.alarm.domain.AlarmSeverity;
import com.fabpulse.alarm.domain.AlarmStatus;
import com.fabpulse.alarm.domain.AlarmType;

public record AlarmResponse(
		Long id,
		String equipmentId,
		AlarmType alarmType,
		AlarmSeverity severity,
		AlarmStatus status,
		String alarmCode,
		String message,
		Instant openedAt,
		Instant acknowledgedAt,
		String acknowledgedBy,
		Instant resolvedAt,
		String resolvedBy,
		String resolutionNote) {

	public static AlarmResponse from(Alarm alarm) {
		return new AlarmResponse(alarm.getId(), alarm.getEquipment().getEquipmentCode(), alarm.getAlarmType(),
				alarm.getSeverity(), alarm.getStatus(), alarm.getAlarmCode(), alarm.getMessage(), alarm.getOpenedAt(),
				alarm.getAcknowledgedAt(), alarm.getAcknowledgedBy(), alarm.getResolvedAt(), alarm.getResolvedBy(),
				alarm.getResolutionNote());
	}

}
