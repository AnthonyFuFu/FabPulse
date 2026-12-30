package com.fabpulse.alarm.service;

import java.time.Clock;
import java.time.Instant;

import com.fabpulse.alarm.domain.Alarm;
import com.fabpulse.alarm.domain.AlarmChanged;
import com.fabpulse.alarm.domain.AlarmStatus;
import com.fabpulse.alarm.domain.AlarmType;
import com.fabpulse.alarm.dto.AcknowledgeAlarmRequest;
import com.fabpulse.alarm.dto.AlarmQuery;
import com.fabpulse.alarm.dto.AlarmResponse;
import com.fabpulse.alarm.dto.ResolveAlarmRequest;
import com.fabpulse.alarm.repository.AlarmRepository;
import com.fabpulse.alarm.repository.AlarmSpecifications;
import com.fabpulse.common.dto.PageQuery;
import com.fabpulse.common.dto.PageResponse;
import com.fabpulse.common.exception.ConflictException;
import com.fabpulse.common.exception.ResourceNotFoundException;
import com.fabpulse.equipment.domain.Equipment;
import com.fabpulse.equipment.domain.EquipmentStatus;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 警報的處理流程：OPEN → ACKNOWLEDGED → RESOLVED。 */
@Service
public class AlarmService {

	private static final String SYSTEM = "system";

	private final AlarmRepository alarmRepository;

	private final Clock clock;

	private final ApplicationEventPublisher events;

	public AlarmService(AlarmRepository alarmRepository, Clock clock, ApplicationEventPublisher events) {
		this.alarmRepository = alarmRepository;
		this.clock = clock;
		this.events = events;
	}

	/** 同一台設備的同一種警報解除之前，不會再建立一筆；呼叫端要先鎖住設備。 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void raise(Equipment equipment, AlarmType type, String alarmCode, String message, Instant openedAt) {
		if (alarmRepository.findByEquipmentIdAndAlarmTypeAndStatusNot(equipment.getId(), type, AlarmStatus.RESOLVED)
			.isEmpty()) {
			Alarm alarm = alarmRepository.save(new Alarm(equipment, type, alarmCode, message, openedAt));
			events.publishEvent(AlarmChanged.from(alarm));
		}
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public void resolveAutomatically(Equipment equipment, AlarmType type, String note, Instant resolvedAt) {
		alarmRepository.findByEquipmentIdAndAlarmTypeAndStatusNot(equipment.getId(), type, AlarmStatus.RESOLVED)
			.ifPresent(alarm -> {
				alarm.resolve(SYSTEM, note, resolvedAt);
				events.publishEvent(AlarmChanged.from(alarm));
			});
	}

	@Transactional(readOnly = true)
	public PageResponse<AlarmResponse> search(AlarmQuery query) {
		var page = new PageQuery(query.page(), query.size()).newestFirst("openedAt");
		return PageResponse.from(alarmRepository.findAll(AlarmSpecifications.matching(query), page), AlarmResponse::from);
	}

	@Transactional(readOnly = true)
	public AlarmResponse get(Long id) {
		return AlarmResponse.from(require(id));
	}

	@Transactional
	public AlarmResponse acknowledge(Long id, AcknowledgeAlarmRequest request) {
		Alarm alarm = require(id);
		if (alarm.getStatus() != AlarmStatus.OPEN) {
			throw new ConflictException(alarm.getStatus() == AlarmStatus.ACKNOWLEDGED
					? "這筆警報已經由 %s 確認處理。".formatted(alarm.getAcknowledgedBy()) : "這筆警報已經解除。");
		}
		alarm.acknowledge(request.acknowledgedBy().strip(), clock.instant());
		events.publishEvent(AlarmChanged.from(alarm));
		return AlarmResponse.from(alarm);
	}

	@Transactional
	public AlarmResponse resolve(Long id, ResolveAlarmRequest request) {
		Alarm alarm = require(id);
		if (alarm.getStatus() == AlarmStatus.OPEN) {
			throw new ConflictException("請先確認處理，再解除警報。");
		}
		if (alarm.getStatus() == AlarmStatus.RESOLVED) {
			throw new ConflictException("這筆警報已經解除。");
		}
		if (isStillHappening(alarm)) {
			throw new ConflictException("設備 %s 還沒恢復，不能解除警報。".formatted(alarm.getEquipment().getEquipmentCode()));
		}
		alarm.resolve(request.resolvedBy().strip(), request.resolutionNote().strip(), clock.instant());
		events.publishEvent(AlarmChanged.from(alarm));
		return AlarmResponse.from(alarm);
	}

	/** 問題還在時解除，之後就不會再有警報提醒。 */
	private static boolean isStillHappening(Alarm alarm) {
		EquipmentStatus current = alarm.getEquipment().getCurrentStatus();
		return switch (alarm.getAlarmType()) {
			// 停機後又失聯時，無法確認已經恢復
			case EQUIPMENT_DOWN -> current == EquipmentStatus.DOWN || current == EquipmentStatus.UNKNOWN;
			case EQUIPMENT_OFFLINE -> current == EquipmentStatus.UNKNOWN;
			// 批次還沒出站時，下次檢查會再建立一筆
			case EVENT_DELAYED, STATUS_FLAPPING, PROCESS_OUT_OF_CONTROL, PROCESS_OVERTIME -> false;
		};
	}

	private Alarm require(Long id) {
		return alarmRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("找不到警報 " + id));
	}

}
