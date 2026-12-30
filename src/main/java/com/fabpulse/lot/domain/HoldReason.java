package com.fabpulse.lot.domain;

public enum HoldReason {

	/** 超過製程允許的等待時間還沒開始下一步。 */
	QUEUE_TIME_EXCEEDED,
	/** 步驟、設備或配方與製程流程不符。 */
	MISPROCESS,
	/** 太久沒有進度，系統紀錄可能與現場不一致。 */
	STALLED,
	/** 用了已經停用的原料。 */
	MATERIAL_BLOCKED

}
