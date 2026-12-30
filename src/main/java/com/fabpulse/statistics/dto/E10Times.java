package com.fabpulse.statistics.dto;

/** 依 SEMI E10 分類的秒數；全部加起來等於整段時間。unknownSeconds 是失聯，不屬於 E10 的分類。 */
public record E10Times(long productiveSeconds, long standbySeconds, long engineeringSeconds, long scheduledDownSeconds,
		long unscheduledDownSeconds, long unknownSeconds) {

}
