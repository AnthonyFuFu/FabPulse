package com.fabpulse.equipment.dto;

import com.fabpulse.equipment.domain.EquipmentStatus;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** 設備清單的查詢條件；sort 格式為「欄位,方向」，例如 name,desc。 */
public record EquipmentQuery(
		EquipmentStatus status,
		@Size(max = 50) String lineId,
		@Size(max = 100) String keyword,
		@Min(0) @Max(100_000) Integer page,
		@Min(1) @Max(100) Integer size,
		@Pattern(regexp = "(equipmentCode|name|lineId|currentStatus|lastReceivedAt),(asc|desc)",
				message = "格式應為 欄位,asc 或 欄位,desc；可用欄位：equipmentCode、name、lineId、currentStatus、lastReceivedAt") String sort) {

	private static final String UNIQUE_FIELD = "equipmentCode";

	public EquipmentQuery {
		page = page == null ? 0 : page;
		size = size == null ? 20 : size;
		sort = sort == null || sort.isBlank() ? UNIQUE_FIELD + ",asc" : sort;
	}

	public Pageable toPageable() {
		String[] parts = sort.split(",");
		Sort order = Sort.by(Sort.Direction.fromString(parts[1]), parts[0]);
		// 補上唯一欄位，數值相同的資料換頁時才不會重複或遺漏
		return PageRequest.of(page, size, order.and(Sort.by(UNIQUE_FIELD)));
	}

}
