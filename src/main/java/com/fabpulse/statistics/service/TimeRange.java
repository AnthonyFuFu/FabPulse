package com.fabpulse.statistics.service;

import java.time.Duration;
import java.time.Instant;

import com.fabpulse.common.exception.InvalidRequestException;
import com.fabpulse.statistics.dto.TimeRangeQuery;

/** 檢查過的時間範圍。 */
record TimeRange(Instant from, Instant to) {

	private static final Duration DEFAULT_LENGTH = Duration.ofHours(24);

	private static final Duration MAX_LENGTH = Duration.ofDays(31);

	/** 沒有填結束時間就到現在，沒有填開始時間就往前 24 小時；還沒發生的時間不列入統計。 */
	static TimeRange of(TimeRangeQuery query, Instant now) {
		Instant to = query.to() == null || query.to().isAfter(now) ? now : query.to();
		Instant from = query.from() == null ? to.minus(DEFAULT_LENGTH) : query.from();
		if (!from.isBefore(to)) {
			throw new InvalidRequestException("開始時間要早於結束時間，而且不能是未來的時間。");
		}
		if (Duration.between(from, to).compareTo(MAX_LENGTH) > 0) {
			throw new InvalidRequestException("時間範圍最多 31 天。");
		}
		return new TimeRange(from, to);
	}

	Duration length() {
		return Duration.between(from, to);
	}

}
