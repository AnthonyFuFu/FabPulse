package com.fabpulse.loan.dto;

import com.fabpulse.loan.domain.LoanAction;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record LoanActionRequest(@NotNull LoanAction action, @Size(max = 500) String note) {

}
