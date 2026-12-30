package com.fabpulse.equipment.domain;

import java.time.Instant;

/** 設備狀態改變的通知；交易成功後才送給即時推送與監控。 */
public record EquipmentStatusChanged(String equipmentId, EquipmentStatus previousStatus, EquipmentStatus newStatus,
		Instant changedAt) {

}
