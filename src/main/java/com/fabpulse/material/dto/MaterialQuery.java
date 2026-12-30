package com.fabpulse.material.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/** blocked 沒有填時不分是否停用。 */
public record MaterialQuery(
		Boolean blocked,
		@Size(max = 50) String keyword,
		@Min(0) @Max(100_000) Integer page,
		@Min(1) @Max(100) Integer size) {

	public MaterialQuery {
		page = page == null ? 0 : page;
		size = size == null ? 20 : size;
	}

}
