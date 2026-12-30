package com.fabpulse.loan.domain;

import static com.fabpulse.loan.domain.LoanStatus.APPROVED;
import static com.fabpulse.loan.domain.LoanStatus.CANCELLED;
import static com.fabpulse.loan.domain.LoanStatus.IN_USE;
import static com.fabpulse.loan.domain.LoanStatus.QUALIFYING;
import static com.fabpulse.loan.domain.LoanStatus.REJECTED;
import static com.fabpulse.loan.domain.LoanStatus.REQUESTED;
import static com.fabpulse.loan.domain.LoanStatus.RETURNED;

import java.util.Set;

/** 申請之後可以做的操作：在哪些狀態可以做，做完變成什麼狀態。 */
public enum LoanAction {

	APPROVE(APPROVED, REQUESTED),
	REJECT(REJECTED, REQUESTED),
	CANCEL(CANCELLED, REQUESTED, APPROVED),
	START(IN_USE, APPROVED),
	FINISH(QUALIFYING, IN_USE),
	/** 驗證通過，歸還給生產。 */
	PASS(RETURNED, QUALIFYING),
	/** 驗證沒有通過，處理後要重新驗證。 */
	FAIL(QUALIFYING, QUALIFYING);

	private final LoanStatus result;

	private final Set<LoanStatus> allowedFrom;

	LoanAction(LoanStatus result, LoanStatus... allowedFrom) {
		this.result = result;
		this.allowedFrom = Set.of(allowedFrom);
	}

	public boolean isAllowedFrom(LoanStatus status) {
		return allowedFrom.contains(status);
	}

	LoanStatus result() {
		return result;
	}

}
