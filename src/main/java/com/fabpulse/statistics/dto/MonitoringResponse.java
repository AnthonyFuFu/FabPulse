package com.fabpulse.statistics.dto;

import java.time.Instant;
import java.util.List;

/** 全廠在一段時間內的變化；intervals 每一段的長度是 intervalSeconds，最後一段還在進行。 */
public record MonitoringResponse(Instant from, Instant to, long intervalSeconds, List<EquipmentTimeline> equipment,
		List<Interval> intervals) {

	public record EquipmentTimeline(String equipmentId, List<StatusSegment> segments) {

	}

	/** 這段時間完成的加工步驟、完成的批次、被扣留的批次與新的警報。 */
	public record Interval(Instant time, long completedSteps, long completedLots, long heldLots, long alarms) {

	}

}
