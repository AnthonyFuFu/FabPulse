package com.fabpulse.lot.dto;

import java.time.Instant;

/** 流程的一步與實際紀錄；還沒做的步驟，equipmentId 之後的欄位都是 null。 */
public record LotStepResponse(
		int stepNo,
		String name,
		String recipe,
		Integer maxQueueMinutes,
		int standardMinutes,
		String equipmentId,
		String usedRecipe,
		String materialLotId,
		Instant startedAt,
		Instant endedAt,
		Instant dueAt,
		Long waitedSeconds) {

}
