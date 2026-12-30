package com.fabpulse.event.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

public record EventQuery(@Min(0) @Max(100_000) Integer page, @Min(1) @Max(100) Integer size) {

	public EventQuery {
		page = page == null ? 0 : page;
		size = size == null ? 20 : size;
	}

	/** 最新發生的事件排在最前面。 */
	public Pageable toPageable() {
		return PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "occurredAt", "id"));
	}

}
