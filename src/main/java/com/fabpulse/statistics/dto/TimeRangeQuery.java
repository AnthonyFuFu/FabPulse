package com.fabpulse.statistics.dto;

import java.time.Instant;

/** 統計的時間範圍，格式為 ISO 8601；包含 from，不包含 to。 */
public record TimeRangeQuery(Instant from, Instant to) {

}
