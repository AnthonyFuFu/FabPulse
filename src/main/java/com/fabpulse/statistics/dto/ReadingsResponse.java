package com.fabpulse.statistics.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** 感測數值；每一點是 intervalSeconds 秒內的平均，沒有資料的時段不會出現。 */
public record ReadingsResponse(String equipmentId, Instant from, Instant to, long intervalSeconds, List<Reading> items) {

	public record Reading(Instant time, BigDecimal temperature, BigDecimal pressure) {

	}

}
