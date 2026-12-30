package com.fabpulse.lot.dto;

import java.time.Instant;

import com.fabpulse.lot.domain.Disposition;
import com.fabpulse.lot.domain.HoldReason;
import com.fabpulse.lot.domain.LotStatus;

/** queueDeadline 是最晚開始目前步驟的時間，沒有限制時是 null；reworkCount 是判定重工的次數；releasedBy 是投片的人員，自動投入的是 null。 */
public record LotResponse(
		String lotId,
		int waferCount,
		LotStatus status,
		int currentStepNo,
		String currentStepName,
		int totalSteps,
		Instant queueDeadline,
		HoldReason holdReason,
		String holdMessage,
		Instant heldAt,
		Disposition disposition,
		String disposedBy,
		Instant disposedAt,
		String dispositionNote,
		Instant startedAt,
		Instant lastProgressAt,
		Instant completedAt,
		int reworkCount,
		String releasedBy) {

}
