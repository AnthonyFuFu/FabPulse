package com.fabpulse.loan.domain;

/** 借用進度改變的通知；交易成功後才送給即時推送。 */
public record LoanChanged(Long loanId, String equipmentId, LoanStatus status) {

	public static LoanChanged from(EquipmentLoan loan) {
		return new LoanChanged(loan.getId(), loan.getEquipment().getEquipmentCode(), loan.getStatus());
	}

}
