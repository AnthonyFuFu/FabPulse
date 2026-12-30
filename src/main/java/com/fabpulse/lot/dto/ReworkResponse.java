package com.fabpulse.lot.dto;

import java.time.Instant;

import com.fabpulse.lot.domain.HoldReason;

/** 一次重工：從哪一步重做，以及當時被扣留的原因。 */
public record ReworkResponse(int stepNo, String stepName, HoldReason holdReason, String operator, String note,
		Instant reworkedAt) {

}
