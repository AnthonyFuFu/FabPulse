package com.fabpulse.loan.dto;

import com.fabpulse.loan.domain.LoanAction;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record LoanActionRequest(@NotNull LoanAction action, @NotBlank @Size(max = 100) String operator,
		@Size(max = 500) String note) {

}
