package com.fabpulse.loan.domain;

/** 借用設備的用途；決定這段時間算工程時間還是計畫停機。依據見 docs/references.md。 */
public enum LoanPurpose {

	/** 新產品的試作批。 */
	PRODUCT_DEVELOPMENT,
	/** 只做部分步驟的製程實驗。 */
	PROCESS_DEVELOPMENT,
	/** 用測試批確認設備功能。 */
	EQUIPMENT_VERIFICATION,
	/** 預防保養；算計畫停機，不算工程時間。 */
	PREVENTIVE_MAINTENANCE;

	public boolean isMaintenance() {
		return this == PREVENTIVE_MAINTENANCE;
	}

}
