package com.fabpulse.alarm.repository;

import java.util.Optional;

import com.fabpulse.alarm.domain.Alarm;
import com.fabpulse.alarm.domain.AlarmStatus;
import com.fabpulse.alarm.domain.AlarmType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface AlarmRepository extends JpaRepository<Alarm, Long>, JpaSpecificationExecutor<Alarm> {

	/** 清單要顯示設備代碼，一次取出，避免每一筆再查一次。 */
	@Override
	@EntityGraph(attributePaths = "equipment")
	Page<Alarm> findAll(Specification<Alarm> specification, Pageable pageable);

	Optional<Alarm> findByEquipmentIdAndAlarmTypeAndStatusNot(Long equipmentId, AlarmType alarmType, AlarmStatus status);

}
