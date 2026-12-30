package com.fabpulse.event.service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import com.fabpulse.alarm.service.AlarmRules;
import com.fabpulse.equipment.domain.Equipment;
import com.fabpulse.equipment.domain.EquipmentStatus;
import com.fabpulse.equipment.repository.EquipmentRepository;
import com.fabpulse.equipment.service.EquipmentStatusService;
import com.fabpulse.event.domain.EquipmentEvent;
import com.fabpulse.event.domain.EventType;
import com.fabpulse.event.domain.ProcessingStatus;
import com.fabpulse.event.domain.RejectionReason;
import com.fabpulse.event.dto.EventMessage;
import com.fabpulse.event.dto.IncomingMessage;
import com.fabpulse.event.repository.EquipmentEventRepository;
import com.fabpulse.lot.dto.LotReport;
import com.fabpulse.lot.service.LotTracker;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 一筆事件的保存、狀態更新與警報在同一個交易完成，不會只做到一半。 */
@Component
class EventProcessor {

	private static final Logger log = LoggerFactory.getLogger(EventProcessor.class);

	private final EquipmentRepository equipmentRepository;

	private final EquipmentEventRepository eventRepository;

	private final EquipmentStatusService statusService;

	private final AlarmRules alarmRules;

	private final LotTracker lotTracker;

	private final OvertimeWarnings overtimeWarnings;

	EventProcessor(EquipmentRepository equipmentRepository, EquipmentEventRepository eventRepository,
			EquipmentStatusService statusService, AlarmRules alarmRules, LotTracker lotTracker,
			OvertimeWarnings overtimeWarnings) {
		this.equipmentRepository = equipmentRepository;
		this.eventRepository = eventRepository;
		this.statusService = statusService;
		this.alarmRules = alarmRules;
		this.lotTracker = lotTracker;
		this.overtimeWarnings = overtimeWarnings;
	}

	@Transactional
	public IngestionResult process(IncomingMessage incoming, EventMessage message) {
		Equipment equipment = equipmentRepository.findForUpdate(message.equipmentId(), message.lineId())
			.orElseThrow(() -> new RejectedMessageException(RejectionReason.UNKNOWN_EQUIPMENT,
					"%s 沒有登記設備 %s".formatted(message.lineId(), message.equipmentId())));
		if (eventRepository.existsByEventId(message.eventId())) {
			log.debug("Duplicate event {}", message.eventId());
			return IngestionResult.DUPLICATE;
		}

		boolean newer = equipment.isNewer(message.occurredAt(), message.sequence());
		EquipmentEvent event = eventRepository.saveAndFlush(new EquipmentEvent(equipment, message.eventId(),
				message.eventType(), message.status(), message.occurredAt(), incoming.receivedAt(), message.sequence(),
				new String(incoming.payload(), StandardCharsets.UTF_8),
				newer ? ProcessingStatus.APPLIED : ProcessingStatus.STALE));

		equipment.recordReceived(incoming.receivedAt());
		alarmRules.onMessageReceived(equipment, message.occurredAt(), incoming.receivedAt());
		if (newer) {
			equipment.recordApplied(message.occurredAt(), message.sequence());
			if (message.status() != null && message.status() != equipment.getCurrentStatus()) {
				statusService.change(equipment, message.status(), event.getId(), message.occurredAt());
				alarmRules.onStatusChanged(equipment, message.occurredAt(), incoming.receivedAt(), message.data());
			}
			if (message.eventType() == EventType.METRIC_REPORTED && message.status() == EquipmentStatus.RUN) {
				alarmRules.onReading(equipment, message.data(), incoming.receivedAt());
			}
		}
		trackLot(equipment, message, incoming.receivedAt());
		return IngestionResult.STORED;
	}

	private void trackLot(Equipment equipment, EventMessage message, Instant receivedAt) {
		if (message.eventType() != EventType.LOT_STARTED && message.eventType() != EventType.LOT_COMPLETED) {
			return;
		}
		LotReport report = LotReport.from(message.data()).orElseThrow();
		if (!lotTracker.isKnownStep(report.stepNo())) {
			throw new RejectedMessageException(RejectionReason.INVALID_FIELD, "製程流程沒有第 %d 步".formatted(report.stepNo()));
		}
		if (message.eventType() == EventType.LOT_STARTED) {
			lotTracker.onStarted(equipment, report, message.occurredAt());
		}
		else {
			lotTracker.onCompleted(report, message.occurredAt());
			overtimeWarnings.onTrackedOut(equipment, receivedAt);
		}
	}

}
