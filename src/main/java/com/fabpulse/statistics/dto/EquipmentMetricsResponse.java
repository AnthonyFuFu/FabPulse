package com.fabpulse.statistics.dto;

import java.time.Instant;
import java.util.List;

/**
 * 設備在 from 到 to 之間的統計；四種狀態的秒數加起來等於整段時間。
 * 平均時間是 null 代表這段時間沒有可以計算的紀錄。
 */
public record EquipmentMetricsResponse(
		String equipmentId,
		Instant from,
		Instant to,
		long runSeconds,
		long idleSeconds,
		long downSeconds,
		long unknownSeconds,
		long statusChangeCount,
		long downCount,
		Long averageRecoverySeconds,
		Long averageAcknowledgeSeconds,
		E10Times e10,
		List<StatusSegment> segments) {

}
