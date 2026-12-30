package com.fabpulse.loan.domain;

public enum LoanStatus {

	REQUESTED,
	APPROVED,
	REJECTED,
	CANCELLED,
	IN_USE,
	/** 使用完畢，還沒通過驗證，不能歸還給生產。 */
	QUALIFYING,
	RETURNED

}
