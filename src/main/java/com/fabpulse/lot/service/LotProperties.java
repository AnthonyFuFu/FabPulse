package com.fabpulse.lot.service;

import java.time.Duration;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * hourLength 是標準時間的 1 小時在系統裡代表多久，展示時縮短；overtimeGrace 是超過標準時間多久才警告。
 */
@Validated
@ConfigurationProperties("fabpulse.lot")
public record LotProperties(@NotNull Duration checkInterval, @NotNull Duration grace, @NotNull Duration stalledAfter,
		@Min(1) int maxReleased, @NotNull Duration hourLength, @NotNull Duration overtimeGrace) {

}
