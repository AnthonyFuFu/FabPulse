package com.fabpulse.employee.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(@NotBlank @Size(max = 20) String employeeId, @NotBlank @Size(max = 72) String password) {

	/** 避免密碼出現在紀錄裡。 */
	@Override
	public String toString() {
		return "LoginRequest[employeeId=" + employeeId + "]";
	}

}
