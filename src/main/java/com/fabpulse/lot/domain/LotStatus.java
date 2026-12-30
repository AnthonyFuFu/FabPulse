package com.fabpulse.lot.domain;

public enum LotStatus {

	/** 等待下一步。 */
	WAITING,
	/** 正在設備上加工。 */
	PROCESSING,
	/** 發現異常，等待人員判定。 */
	HOLD,
	/** 做完全部步驟。 */
	COMPLETED,
	/** 扣留後已經判定，不再追蹤。 */
	CLOSED

}
