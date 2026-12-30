package com.fabpulse.lot.dto;

import java.time.Instant;
import java.util.List;

import com.fabpulse.lot.domain.LotStatus;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/** 填了 equipmentId 時，from 與 to 是批次在這台設備上加工的時間；沒有填時是批次投片的時間。released 是 true 時只列出人員投的批次。 */
public record LotQuery(
		List<LotStatus> status,
		@Size(max = 50) String equipmentId,
		@Size(max = 50) String materialLotId,
		@Size(max = 50) String keyword,
		Boolean released,
		Instant from,
		Instant to,
		@Min(0) @Max(100_000) Integer page,
		@Min(1) @Max(100) Integer size) {

	public LotQuery {
		page = page == null ? 0 : page;
		size = size == null ? 20 : size;
	}

}
