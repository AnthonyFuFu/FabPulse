package com.fabpulse.equipment.repository;

import java.time.Instant;
import java.util.Optional;

import com.fabpulse.equipment.domain.EquipmentStatusHistory;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface EquipmentStatusHistoryRepository extends JpaRepository<EquipmentStatusHistory, Long> {

	Optional<EquipmentStatusHistory> findByEquipmentIdAndEndedAtIsNull(Long equipmentId);

	Page<EquipmentStatusHistory> findByEquipmentId(Long equipmentId, Pageable pageable);

	@Query("""
			select count(h) from EquipmentStatusHistory h
			where h.equipment.id = :equipmentId and h.startedAt >= :since
			  and ((h.previousStatus = RUN and h.newStatus = DOWN) or (h.previousStatus = DOWN and h.newStatus = RUN))
			""")
	long countRunDownChanges(Long equipmentId, Instant since);

}
