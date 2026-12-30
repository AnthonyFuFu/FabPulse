package com.fabpulse.alarm.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.stream.Collectors;

import com.fabpulse.alarm.domain.AlarmType;
import com.fabpulse.equipment.domain.Equipment;
import com.fabpulse.equipment.domain.EquipmentStatus;
import com.fabpulse.equipment.repository.EquipmentStatusHistoryRepository;

import org.springframework.stereotype.Component;

/** 決定什麼情況要建立或自動解除警報；門檻在設定檔的 fabpulse.alarm。 */
@Component
public class AlarmRules {

	private final AlarmService alarmService;

	private final EquipmentStatusHistoryRepository historyRepository;

	private final AlarmProperties properties;

	public AlarmRules(AlarmService alarmService, EquipmentStatusHistoryRepository historyRepository,
			AlarmProperties properties) {
		this.alarmService = alarmService;
		this.historyRepository = historyRepository;
		this.properties = properties;
	}

	public void onMessageReceived(Equipment equipment, Instant occurredAt, Instant receivedAt) {
		alarmService.resolveAutomatically(equipment, AlarmType.EQUIPMENT_OFFLINE, "設備已恢復回報", receivedAt);
		Duration delay = Duration.between(occurredAt, receivedAt);
		if (delay.compareTo(properties.delayedAfter()) > 0) {
			alarmService.raise(equipment, AlarmType.EVENT_DELAYED, null, "事件延遲 %d 秒才送達".formatted(delay.toSeconds()),
					receivedAt);
		}
	}

	/** 停機恢復後不會自動解除，由人員確認排除後手動解除。 */
	public void onStatusChanged(Equipment equipment, Instant occurredAt, Instant receivedAt, Map<String, Object> data) {
		if (equipment.getCurrentStatus() == EquipmentStatus.DOWN) {
			String message = text(data, "message");
			alarmService.raise(equipment, AlarmType.EQUIPMENT_DOWN, text(data, "alarmCode"),
					message == null ? "設備停機" : message, receivedAt);
		}
		long changes = historyRepository.countRunDownChanges(equipment.getId(),
				occurredAt.minus(properties.flappingWindow()));
		if (changes >= properties.flappingChanges()) {
			alarmService.raise(equipment, AlarmType.STATUS_FLAPPING, null, "%d 分鐘內在 RUN 與 DOWN 之間切換 %d 次"
				.formatted(properties.flappingWindow().toMinutes(), changes), receivedAt);
		}
	}

	/** 同一次回報有多個數值超出界限時，寫在同一筆警報。 */
	public void onReading(Equipment equipment, Map<String, Object> data, Instant receivedAt) {
		if (data == null) {
			return;
		}
		String violations = properties.controlLimits()
			.entrySet()
			.stream()
			.filter(limit -> data.get(limit.getKey()) instanceof Number value
					&& limit.getValue().isViolatedBy(value.doubleValue()))
			.map(limit -> "%s %s，管制界限 %.1f～%.1f".formatted(limit.getValue().label(), data.get(limit.getKey()),
					limit.getValue().lower(), limit.getValue().upper()))
			.sorted()
			.collect(Collectors.joining("；"));
		if (!violations.isEmpty()) {
			alarmService.raise(equipment, AlarmType.PROCESS_OUT_OF_CONTROL, null, violations, receivedAt);
		}
	}

	public void onOffline(Equipment equipment, Instant detectedAt) {
		alarmService.raise(equipment, AlarmType.EQUIPMENT_OFFLINE, null,
				"超過 %d 秒沒有回報".formatted(properties.offlineAfter().toSeconds()), detectedAt);
	}

	public void onOvertime(Equipment equipment, String message, Instant detectedAt) {
		alarmService.raise(equipment, AlarmType.PROCESS_OVERTIME, null, message, detectedAt);
	}

	public void onOvertimeEnded(Equipment equipment, Instant at) {
		alarmService.resolveAutomatically(equipment, AlarmType.PROCESS_OVERTIME, "批次已經出站", at);
	}

	private static String text(Map<String, Object> data, String key) {
		return data != null && data.get(key) instanceof String value && !value.isBlank() ? value : null;
	}

}
