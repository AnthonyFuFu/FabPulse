package com.fabpulse.event.service;

import java.nio.charset.StandardCharsets;

import com.fabpulse.equipment.domain.Equipment;
import com.fabpulse.equipment.repository.EquipmentRepository;
import com.fabpulse.event.domain.EquipmentEvent;
import com.fabpulse.event.domain.RejectedMessage;
import com.fabpulse.event.domain.RejectionReason;
import com.fabpulse.event.dto.EventMessage;
import com.fabpulse.event.dto.IncomingMessage;
import com.fabpulse.event.repository.EquipmentEventRepository;
import com.fabpulse.event.repository.RejectedMessageRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * 檢查並保存設備事件。
 *
 * <p>
 * 內容有問題的訊息會存進 rejected_message，不會丟出例外；資料庫連不上時例外會往外丟，由呼叫端決定何時重試。
 */
@Service
public class EventIngestionService {

	private static final Logger log = LoggerFactory.getLogger(EventIngestionService.class);

	private final EventMessageParser parser;

	private final EquipmentRepository equipmentRepository;

	private final EquipmentEventRepository eventRepository;

	private final RejectedMessageRepository rejectedMessageRepository;

	EventIngestionService(EventMessageParser parser, EquipmentRepository equipmentRepository,
			EquipmentEventRepository eventRepository, RejectedMessageRepository rejectedMessageRepository) {
		this.parser = parser;
		this.equipmentRepository = equipmentRepository;
		this.eventRepository = eventRepository;
		this.rejectedMessageRepository = rejectedMessageRepository;
	}

	public IngestionResult ingest(IncomingMessage incoming) {
		try {
			return store(incoming, parser.parse(incoming));
		}
		catch (RejectedMessageException exception) {
			reject(incoming, exception);
			return IngestionResult.REJECTED;
		}
	}

	private IngestionResult store(IncomingMessage incoming, EventMessage message) {
		if (eventRepository.existsByEventId(message.eventId())) {
			log.debug("Duplicate event {}", message.eventId());
			return IngestionResult.DUPLICATE;
		}
		Equipment equipment = equipmentRepository.findByEquipmentCodeAndLineId(message.equipmentId(), message.lineId())
			.orElseThrow(() -> new RejectedMessageException(RejectionReason.UNKNOWN_EQUIPMENT,
					"%s 沒有登記設備 %s".formatted(message.lineId(), message.equipmentId())));
		try {
			eventRepository.save(new EquipmentEvent(equipment, message.eventId(), message.eventType(),
					message.status(), message.occurredAt(), incoming.receivedAt(), message.sequence(),
					new String(incoming.payload(), StandardCharsets.UTF_8)));
			return IngestionResult.STORED;
		}
		catch (DataIntegrityViolationException exception) {
			// 唯一鍵是最後一道防線：檢查之後才被別的執行個體寫入，仍視為重複
			if (eventRepository.existsByEventId(message.eventId())) {
				return IngestionResult.DUPLICATE;
			}
			throw new RejectedMessageException(RejectionReason.UNSTORABLE_CONTENT,
					exception.getMostSpecificCause().getMessage());
		}
	}

	private void reject(IncomingMessage incoming, RejectedMessageException exception) {
		log.warn("Rejected message from {}: {} {}", incoming.source(), exception.reason(), exception.getMessage());
		rejectedMessageRepository.save(new RejectedMessage(incoming.source(),
				new String(incoming.payload(), StandardCharsets.UTF_8), exception.reason(), exception.getMessage(),
				incoming.receivedAt()));
	}

}
