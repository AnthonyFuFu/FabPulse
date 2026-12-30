package com.fabpulse.event.repository;

import java.time.Instant;
import java.util.Collection;

import com.fabpulse.event.domain.EquipmentEvent;
import com.fabpulse.event.domain.EventType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface EquipmentEventRepository extends JpaRepository<EquipmentEvent, Long> {

	boolean existsByEventId(String eventId);

	Page<EquipmentEvent> findByEquipmentIdAndEventTypeIn(Long equipmentId, Collection<EventType> eventTypes, Pageable pageable);

	@Modifying
	@Query("DELETE FROM EquipmentEvent e WHERE e.eventType IN :eventTypes AND e.receivedAt < :before")
	int deleteReceivedBefore(Collection<EventType> eventTypes, Instant before);

}
