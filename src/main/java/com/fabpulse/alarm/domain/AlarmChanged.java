package com.fabpulse.alarm.domain;

/** 警報建立、確認或解除的通知；交易成功後才送給即時推送與監控。 */
public record AlarmChanged(Long alarmId, String equipmentId, AlarmType alarmType, AlarmSeverity severity,
		AlarmStatus status) {

	public static AlarmChanged from(Alarm alarm) {
		return new AlarmChanged(alarm.getId(), alarm.getEquipment().getEquipmentCode(), alarm.getAlarmType(),
				alarm.getSeverity(), alarm.getStatus());
	}

}
