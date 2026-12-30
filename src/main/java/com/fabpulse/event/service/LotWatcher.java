package com.fabpulse.event.service;

import java.time.Clock;
import java.time.Instant;

import com.fabpulse.lot.repository.LotRepository;
import com.fabpulse.lot.service.LotProperties;
import com.fabpulse.lot.service.LotTracker;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** 定期警告加工超時的批次，扣留超過等待時限或太久沒有進度的批次；後端剛恢復接收時，先等暫存的訊息處理完。 */
@Component
class LotWatcher {

	private final LotRepository lotRepository;

	private final LotTracker lotTracker;

	private final OvertimeWarnings overtimeWarnings;

	private final LotProperties properties;

	private final MessageReceiver receiver;

	private final TransactionTemplate transaction;

	private final Clock clock;

	LotWatcher(LotRepository lotRepository, LotTracker lotTracker, OvertimeWarnings overtimeWarnings,
			LotProperties properties, MessageReceiver receiver, TransactionTemplate transaction, Clock clock) {
		this.lotRepository = lotRepository;
		this.lotTracker = lotTracker;
		this.overtimeWarnings = overtimeWarnings;
		this.properties = properties;
		this.receiver = receiver;
		this.transaction = transaction;
		this.clock = clock;
	}

	@Scheduled(initialDelayString = "${fabpulse.lot.check-interval}", fixedDelayString = "${fabpulse.lot.check-interval}")
	void check() {
		Instant now = clock.instant();
		Instant overdueBefore = now.minus(properties.grace());
		if (receiver.receivingSince().filter(since -> since.isBefore(overdueBefore)).isEmpty()) {
			return;
		}
		overtimeWarnings.check(now);
		for (String lotCode : lotRepository.findCodesToCheck(overdueBefore, now.minus(properties.stalledAfter()))) {
			transaction.executeWithoutResult(status -> lotTracker.holdIfOverdue(lotCode, now));
		}
	}

}
