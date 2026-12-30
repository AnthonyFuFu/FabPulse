package com.fabpulse.loan.dto;

import java.time.Instant;

import com.fabpulse.loan.domain.LoanPurpose;
import com.fabpulse.loan.domain.LoanStatus;

/** overdue 代表超過預定時間還沒歸還。 */
public record LoanResponse(
		long id,
		String equipmentId,
		String equipmentName,
		String ownerDepartment,
		String borrowerDepartment,
		LoanPurpose purpose,
		String reason,
		Instant plannedStart,
		Instant plannedEnd,
		LoanStatus status,
		boolean overdue,
		Instant startedAt,
		Instant returnedAt) {

}
