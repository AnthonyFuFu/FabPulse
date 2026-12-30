package com.fabpulse.event.service;

import java.time.Clock;
import java.time.Instant;

import com.fabpulse.alarm.service.AlarmProperties;
import com.fabpulse.alarm.service.AlarmRules;
import com.fabpulse.equipment.domain.EquipmentStatus;
import com.fabpulse.equipment.repository.EquipmentRepository;
import com.fabpulse.equipment.service.EquipmentStatusService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 定期找出超過期限沒有回報的設備，標示為 UNKNOWN 並建立失聯警報。
 *
 * <p>
 * 後端自己沒有在正常接收時不檢查，而且恢復接收後要再等一個完整的期限，避免把後端、Broker 或資料庫的問題誤報成設備失聯。
 */
@Component
class OfflineDetector {

	private static final Logger log = LoggerFactory.getLogger(OfflineDetector.class);

	private final EquipmentRepository equipmentRepository;

	private final EquipmentStatusService statusService;

	private final AlarmRules alarmRules;

	private final AlarmProperties properties;

	private final MessageReceiver receiver;

	private final TransactionTemplate transaction;

	private final Clock clock;

	OfflineDetector(EquipmentRepository equipmentRepository, EquipmentStatusService statusService,
			AlarmRules alarmRules, AlarmProperties properties, MessageReceiver receiver,
			TransactionTemplate transaction, Clock clock) {
		this.equipmentRepository = equipmentRepository;
		this.statusService = statusService;
		this.alarmRules = alarmRules;
		this.properties = properties;
		this.receiver = receiver;
		this.transaction = transaction;
		this.clock = clock;
	}

	@Scheduled(initialDelayString = "${fabpulse.alarm.offline-check-interval}",
			fixedDelayString = "${fabpulse.alarm.offline-check-interval}")
	void check() {
		Instant deadline = clock.instant().minus(properties.offlineAfter());
		boolean receivingLongEnough = receiver.receivingSince().filter(since -> since.isBefore(deadline)).isPresent();
		if (!receivingLongEnough) {
			return;
		}
		for (Long equipmentId : equipmentRepository.findIdsSilentSince(deadline)) {
			transaction.executeWithoutResult(status -> markOffline(equipmentId, deadline));
		}
	}

	private void markOffline(Long equipmentId, Instant deadline) {
		var equipment = equipmentRepository.findForUpdate(equipmentId).orElseThrow();
		// 取得鎖之前可能剛好收到訊息，再確認一次
		if (equipment.getCurrentStatus() == EquipmentStatus.UNKNOWN || !equipment.getLastReceivedAt().isBefore(deadline)) {
			return;
		}
		Instant now = clock.instant();
		log.warn("Equipment {} is offline, last message at {}", equipment.getEquipmentCode(),
				equipment.getLastReceivedAt());
		statusService.change(equipment, EquipmentStatus.UNKNOWN, null, now);
		alarmRules.onOffline(equipment, now);
	}

}
