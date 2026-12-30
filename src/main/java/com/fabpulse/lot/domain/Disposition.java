package com.fabpulse.lot.domain;

/** 扣留後的判定；只記錄決定，不會派工。 */
public enum Disposition {

	/** 重工。 */
	REWORK,
	/** 報廢。 */
	SCRAP,
	/** 判定可以照常使用。 */
	USE_AS_IS

}
