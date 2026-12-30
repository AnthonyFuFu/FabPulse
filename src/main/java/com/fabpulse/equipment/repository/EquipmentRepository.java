package com.fabpulse.equipment.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.fabpulse.equipment.domain.Equipment;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface EquipmentRepository extends JpaRepository<Equipment, Long>, JpaSpecificationExecutor<Equipment> {

	Optional<Equipment> findByEquipmentCode(String equipmentCode);

	/** 鎖住這台設備，讓事件處理與失聯檢查不會同時修改狀態。 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select e from Equipment e where e.equipmentCode = :equipmentCode and e.lineId = :lineId")
	Optional<Equipment> findForUpdate(String equipmentCode, String lineId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select e from Equipment e where e.id = :id")
	Optional<Equipment> findForUpdate(Long id);

	@Query("select e.id from Equipment e where e.currentStatus <> UNKNOWN and e.lastReceivedAt < :deadline order by e.id")
	List<Long> findIdsSilentSince(Instant deadline);

}
