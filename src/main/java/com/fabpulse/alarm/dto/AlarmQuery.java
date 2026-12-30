package com.fabpulse.alarm.dto;

import java.time.Instant;
import java.util.List;

import com.fabpulse.alarm.domain.AlarmSeverity;
import com.fabpulse.alarm.domain.AlarmStatus;
import com.fabpulse.alarm.domain.AlarmType;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/** status 可以填多個，用逗號分隔；from 與 to 是建立時間的範圍，格式為 ISO 8601。 */
public record AlarmQuery(
		@Size(max = 50) String equipmentId,
		List<AlarmStatus> status,
		AlarmSeverity severity,
		AlarmType alarmType,
		Instant from,
		Instant to,
		@Min(0) @Max(100_000) Integer page,
		@Min(1) @Max(100) Integer size) {

	public AlarmQuery {
		page = page == null ? 0 : page;
		size = size == null ? 20 : size;
	}

}
