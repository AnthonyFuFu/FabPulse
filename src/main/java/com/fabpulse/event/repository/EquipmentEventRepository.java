package com.fabpulse.event.repository;

import com.fabpulse.event.domain.EquipmentEvent;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EquipmentEventRepository extends JpaRepository<EquipmentEvent, Long> {

	boolean existsByEventId(String eventId);

	Page<EquipmentEvent> findByEquipmentId(Long equipmentId, Pageable pageable);

}
