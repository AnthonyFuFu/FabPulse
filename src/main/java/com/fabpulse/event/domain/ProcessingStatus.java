package com.fabpulse.event.domain;

public enum ProcessingStatus {

	/** 已用來更新設備狀態。 */
	APPLIED,
	/** 比目前狀態舊，只留下紀錄。 */
	STALE

}
