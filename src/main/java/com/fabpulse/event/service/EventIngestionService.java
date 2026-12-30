package com.fabpulse.event.service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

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
 * 檢查並處理設備事件。
 *
 * <p>
 * 內容有問題的訊息會存進 rejected_message，不會丟出例外；資料庫連不上時例外會往外丟，由呼叫端決定何時重試。
 */
@Service
public class EventIngestionService {

	private static final Logger log = LoggerFactory.getLogger(EventIngestionService.class);

	private final EventMessageParser parser;

	private final EventProcessor eventProcessor;

	private final EquipmentEventRepository eventRepository;

	private final RejectedMessageRepository rejectedMessageRepository;

	private final EventMetrics metrics;

	EventIngestionService(EventMessageParser parser, EventProcessor eventProcessor,
			EquipmentEventRepository eventRepository, RejectedMessageRepository rejectedMessageRepository,
			EventMetrics metrics) {
		this.parser = parser;
		this.eventProcessor = eventProcessor;
		this.eventRepository = eventRepository;
		this.rejectedMessageRepository = rejectedMessageRepository;
		this.metrics = metrics;
	}

	public IngestionResult ingest(IncomingMessage incoming) {
		long startedAt = System.nanoTime();
		IngestionResult result = handle(incoming);
		metrics.processed(result, Duration.ofNanos(System.nanoTime() - startedAt));
		return result;
	}

	private IngestionResult handle(IncomingMessage incoming) {
		try {
			EventMessage message = parser.parse(incoming);
			IngestionResult result = store(incoming, message);
			if (result == IngestionResult.STORED) {
				metrics.delivered(Duration.between(message.occurredAt(), incoming.receivedAt()));
			}
			return result;
		}
		catch (RejectedMessageException exception) {
			reject(incoming, exception);
			return IngestionResult.REJECTED;
		}
	}

	private IngestionResult store(IncomingMessage incoming, EventMessage message) {
		try {
			return eventProcessor.process(incoming, message);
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
		log.atWarn()
			.addKeyValue("source", incoming.source())
			.addKeyValue("reason", exception.reason())
			.log("Rejected message from {}: {} {}", incoming.source(), exception.reason(), exception.getMessage());
		rejectedMessageRepository.save(new RejectedMessage(incoming.source(),
				new String(incoming.payload(), StandardCharsets.UTF_8), exception.reason(), exception.getMessage(),
				incoming.receivedAt()));
		metrics.rejected(exception.reason());
	}

}
