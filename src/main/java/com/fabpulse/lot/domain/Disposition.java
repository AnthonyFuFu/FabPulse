package com.fabpulse.lot.domain;

/** 扣留後的判定。 */
public enum Disposition {

	/** 重工：回到曝光重新加工，繼續追蹤。 */
	REWORK,
	/** 報廢，不再追蹤。 */
	SCRAP,
	/** 判定可以照常使用，不再追蹤。 */
	USE_AS_IS

}
