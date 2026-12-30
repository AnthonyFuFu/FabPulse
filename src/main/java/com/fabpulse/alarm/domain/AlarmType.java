package com.fabpulse.alarm.domain;

public enum AlarmType {

	EQUIPMENT_DOWN(AlarmSeverity.CRITICAL),
	EQUIPMENT_OFFLINE(AlarmSeverity.MAJOR),
	EVENT_DELAYED(AlarmSeverity.MINOR),
	STATUS_FLAPPING(AlarmSeverity.MAJOR),
	PROCESS_OUT_OF_CONTROL(AlarmSeverity.MAJOR),
	/** 批次超過標準時間還沒出站。 */
	PROCESS_OVERTIME(AlarmSeverity.MAJOR);

	private final AlarmSeverity severity;

	AlarmType(AlarmSeverity severity) {
		this.severity = severity;
	}

	public AlarmSeverity severity() {
		return severity;
	}

}
