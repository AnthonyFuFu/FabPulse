package com.fabpulse.common.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

public record PageQuery(@Min(0) @Max(100_000) Integer page, @Min(1) @Max(100) Integer size) {

	public PageQuery {
		page = page == null ? 0 : page;
		size = size == null ? 20 : size;
	}

	/** 依時間由新到舊；時間相同時再比 id，換頁才不會重複或遺漏。 */
	public Pageable newestFirst(String timeField) {
		return PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, timeField, "id"));
	}

}
