package com.fabpulse.event.service;

import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

import com.fabpulse.alarm.service.AlarmRules;
import com.fabpulse.equipment.domain.Equipment;
import com.fabpulse.equipment.repository.EquipmentRepository;
import com.fabpulse.lot.domain.LotStep;
import com.fabpulse.lot.domain.ProcessStep;
import com.fabpulse.lot.repository.LotStepRepository;
import com.fabpulse.lot.repository.ProcessStepRepository;
import com.fabpulse.lot.service.LotProperties;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** 批次超過標準時間還沒出站時建立警報，出站後自動解除；每一站都從進站重新計時。 */
@Component
class OvertimeWarnings {

	private final LotStepRepository lotStepRepository;

	private final ProcessStepRepository processStepRepository;

	private final EquipmentRepository equipmentRepository;

	private final AlarmRules alarmRules;

	private final LotProperties properties;

	private final TransactionTemplate transaction;

	OvertimeWarnings(LotStepRepository lotStepRepository, ProcessStepRepository processStepRepository,
			EquipmentRepository equipmentRepository, AlarmRules alarmRules, LotProperties properties,
			TransactionTemplate transaction) {
		this.lotStepRepository = lotStepRepository;
		this.processStepRepository = processStepRepository;
		this.equipmentRepository = equipmentRepository;
		this.alarmRules = alarmRules;
		this.properties = properties;
		this.transaction = transaction;
	}

	void check(Instant now) {
		for (Long equipmentId : lotStepRepository.findEquipmentIdsOverdue(dueBefore(now))) {
			transaction.executeWithoutResult(status -> warn(equipmentId, now));
		}
	}

	/** 同一台設備可能同時加工多批，全部出站才解除；呼叫端已經鎖住設備。 */
	void onTrackedOut(Equipment equipment, Instant now) {
		if (lotStepRepository.findOverdue(equipment.getId(), dueBefore(now)).isEmpty()) {
			alarmRules.onOvertimeEnded(equipment, now);
		}
	}

	private void warn(Long equipmentId, Instant now) {
		Equipment equipment = equipmentRepository.findForUpdate(equipmentId).orElseThrow();
		// 取得鎖之前可能剛好出站，再確認一次
		List<LotStep> overdue = lotStepRepository.findOverdue(equipmentId, dueBefore(now));
		if (overdue.isEmpty()) {
			return;
		}
		ProcessStep step = processStepRepository.findById(overdue.getFirst().getStepNo()).orElseThrow();
		String lots = overdue.stream().map(item -> item.getLot().getLotCode()).collect(Collectors.joining("、"));
		alarmRules.onOvertime(equipment, "%s 做第 %d 步（%s）超過標準時間，還沒出站".formatted(lots, step.getStepNo(), step.getName()),
				now);
	}

	private Instant dueBefore(Instant now) {
		return now.minus(properties.overtimeGrace());
	}

}
