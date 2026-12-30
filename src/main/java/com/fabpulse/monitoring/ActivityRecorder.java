package com.fabpulse.monitoring;

import com.fabpulse.alarm.domain.AlarmChanged;
import com.fabpulse.alarm.domain.AlarmStatus;
import com.fabpulse.alarm.domain.AlarmType;
import com.fabpulse.equipment.domain.EquipmentStatus;
import com.fabpulse.equipment.domain.EquipmentStatusChanged;
import com.fabpulse.lot.domain.HoldReason;
import com.fabpulse.lot.domain.LotChanged;
import com.fabpulse.lot.domain.LotStatus;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/** 狀態、警報與批次改變時，留下紀錄並累計次數；交易成功後才執行，不會記到被還原的改變。 */
@Component
class ActivityRecorder {

	private static final Logger log = LoggerFactory.getLogger(ActivityRecorder.class);

	private final MeterRegistry registry;

	ActivityRecorder(MeterRegistry registry) {
		this.registry = registry;
		for (EquipmentStatus status : EquipmentStatus.values()) {
			statusChanges(status);
		}
		for (AlarmType type : AlarmType.values()) {
			raisedAlarms(type);
		}
		for (HoldReason reason : HoldReason.values()) {
			heldLots(reason);
		}
	}

	@TransactionalEventListener
	void onStatusChanged(EquipmentStatusChanged change) {
		statusChanges(change.newStatus()).increment();
		log.atInfo()
			.addKeyValue("equipmentId", change.equipmentId())
			.addKeyValue("previousStatus", change.previousStatus())
			.addKeyValue("newStatus", change.newStatus())
			.log("Equipment {} changed from {} to {}", change.equipmentId(), change.previousStatus(),
					change.newStatus());
	}

	@TransactionalEventListener
	void onAlarmChanged(AlarmChanged change) {
		if (change.status() == AlarmStatus.OPEN) {
			raisedAlarms(change.alarmType()).increment();
		}
		log.atInfo()
			.addKeyValue("alarmId", change.alarmId())
			.addKeyValue("equipmentId", change.equipmentId())
			.addKeyValue("alarmType", change.alarmType())
			.addKeyValue("alarmStatus", change.status())
			.log("Alarm {} {} of {} is {}", change.alarmId(), change.alarmType(), change.equipmentId(), change.status());
	}

	/** 一般的進度很頻繁，只記錄扣留。 */
	@TransactionalEventListener
	void onLotChanged(LotChanged change) {
		if (change.status() == LotStatus.HOLD) {
			heldLots(change.holdReason()).increment();
			log.atWarn()
				.addKeyValue("lotId", change.lotId())
				.addKeyValue("holdReason", change.holdReason())
				.log("Lot {} is on hold: {}", change.lotId(), change.holdReason());
		}
	}

	private Counter heldLots(HoldReason reason) {
		return Counter.builder("fabpulse.lots.held")
			.description("被扣留的批次")
			.tag("reason", reason.name())
			.register(registry);
	}

	private Counter statusChanges(EquipmentStatus status) {
		return Counter.builder("fabpulse.equipment.status.changes")
			.description("設備改變成這個狀態的次數")
			.tag("status", status.name())
			.register(registry);
	}

	private Counter raisedAlarms(AlarmType type) {
		return Counter.builder("fabpulse.alarms.raised")
			.description("建立的警報")
			.tag("type", type.name())
			.register(registry);
	}

}
