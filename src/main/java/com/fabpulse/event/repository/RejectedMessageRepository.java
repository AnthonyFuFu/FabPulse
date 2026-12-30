package com.fabpulse.event.repository;

import java.time.Instant;

import com.fabpulse.event.domain.RejectedMessage;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface RejectedMessageRepository extends JpaRepository<RejectedMessage, Long> {

	@Modifying
	@Query("DELETE FROM RejectedMessage m WHERE m.receivedAt < :before")
	int deleteReceivedBefore(Instant before);

}
