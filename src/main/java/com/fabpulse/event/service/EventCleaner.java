package com.fabpulse.event.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

import com.fabpulse.event.domain.EventType;
import com.fabpulse.event.repository.EquipmentEventRepository;
import com.fabpulse.event.repository.RejectedMessageRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 每小時刪除過期的定期回報、感測數值與被拒收的訊息；狀態改變與警報事件數量少，而且被歷史紀錄引用，所以保留。 */
@Component
class EventCleaner {

	private static final Logger log = LoggerFactory.getLogger(EventCleaner.class);

	private static final List<EventType> PERIODIC = List.of(EventType.HEARTBEAT, EventType.METRIC_REPORTED,
			EventType.LOT_STARTED, EventType.LOT_COMPLETED);

	private final EquipmentEventRepository eventRepository;

	private final RejectedMessageRepository rejectedRepository;

	private final EventProperties properties;

	private final Clock clock;

	EventCleaner(EquipmentEventRepository eventRepository, RejectedMessageRepository rejectedRepository,
			EventProperties properties, Clock clock) {
		this.eventRepository = eventRepository;
		this.rejectedRepository = rejectedRepository;
		this.properties = properties;
		this.clock = clock;
	}

	@Scheduled(initialDelay = 1, fixedDelay = 60, timeUnit = TimeUnit.MINUTES)
	@Transactional
	void deleteExpired() {
		Instant before = clock.instant().minus(properties.retention());
		int events = eventRepository.deleteReceivedBefore(PERIODIC, before);
		int rejected = rejectedRepository.deleteReceivedBefore(before);
		if (events + rejected > 0) {
			log.info("Deleted {} events and {} rejected messages received before {}", events, rejected, before);
		}
	}

}
