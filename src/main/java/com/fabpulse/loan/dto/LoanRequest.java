package com.fabpulse.loan.dto;

import java.time.Instant;

import com.fabpulse.loan.domain.LoanPurpose;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record LoanRequest(@NotBlank String equipmentId, @NotBlank String departmentCode, @NotNull LoanPurpose purpose,
		@NotBlank @Size(max = 500) String reason, @NotNull Instant plannedStart, @NotNull Instant plannedEnd,
		@NotBlank @Size(max = 100) String requestedBy) {

}
