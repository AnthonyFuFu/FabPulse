package com.fabpulse.material.dto;

import java.time.Instant;

/** lotCount 是用過這批原料的批次數，unfinishedLotCount 是其中還沒完成也還沒判定的。 */
public record MaterialResponse(
		String materialLotId,
		Instant firstUsedAt,
		Instant blockedAt,
		String blockedBy,
		String blockReason,
		long lotCount,
		long unfinishedLotCount) {

}
