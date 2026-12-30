package com.fabpulse.statistics.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** 看最近幾個小時，沒有填時是 24 小時。 */
public record MonitoringQuery(@Min(1) @Max(24) Integer hours) {

	public MonitoringQuery {
		hours = hours == null ? 24 : hours;
	}

}
