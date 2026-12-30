package com.fabpulse.event.dto;

import java.util.List;

import com.fabpulse.event.domain.EventType;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** eventType 可以填多個，用逗號分隔；沒有填就是全部。 */
public record EventQuery(List<EventType> eventType, @Min(0) @Max(100_000) Integer page,
		@Min(1) @Max(100) Integer size) {

	public EventQuery {
		eventType = eventType == null || eventType.isEmpty() ? List.of(EventType.values()) : eventType;
		page = page == null ? 0 : page;
		size = size == null ? 20 : size;
	}

}
