package com.fabpulse.loan.dto;

import java.util.List;

import com.fabpulse.loan.domain.LoanStatus;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public record LoanQuery(List<LoanStatus> status, @Size(max = 50) String equipmentId, @Size(max = 20) String departmentCode,
		@Min(0) @Max(100_000) Integer page, @Min(1) @Max(100) Integer size) {

	public LoanQuery {
		page = page == null ? 0 : page;
		size = size == null ? 20 : size;
	}

}
