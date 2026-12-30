package com.fabpulse.equipment.service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.fabpulse.common.dto.PageResponse;
import com.fabpulse.common.exception.ResourceNotFoundException;
import com.fabpulse.equipment.domain.Equipment;
import com.fabpulse.equipment.dto.EquipmentQuery;
import com.fabpulse.equipment.dto.EquipmentResponse;
import com.fabpulse.equipment.repository.EquipmentRepository;
import com.fabpulse.equipment.repository.EquipmentRepository.AlarmCount;
import com.fabpulse.equipment.repository.EquipmentSpecifications;

import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class EquipmentService {

	private final EquipmentRepository equipmentRepository;

	public EquipmentService(EquipmentRepository equipmentRepository) {
		this.equipmentRepository = equipmentRepository;
	}

	public PageResponse<EquipmentResponse> search(EquipmentQuery query) {
		var condition = EquipmentSpecifications.matching(query.status(), query.lineId(), query.keyword());
		Page<Equipment> page = equipmentRepository.findAll(condition, query.toPageable());
		Map<Long, Long> alarmCounts = countUnresolvedAlarms(page.getContent());
		return PageResponse.from(page,
				equipment -> EquipmentResponse.from(equipment, alarmCounts.getOrDefault(equipment.getId(), 0L)));
	}

	public EquipmentResponse get(String equipmentCode) {
		Equipment equipment = require(equipmentCode);
		return EquipmentResponse.from(equipment,
				countUnresolvedAlarms(List.of(equipment)).getOrDefault(equipment.getId(), 0L));
	}

	public List<String> findLineIds() {
		return equipmentRepository.findLineIds();
	}

	public Equipment require(String equipmentCode) {
		return equipmentRepository.findByEquipmentCode(equipmentCode)
			.orElseThrow(() -> new ResourceNotFoundException("找不到設備 " + equipmentCode));
	}

	private Map<Long, Long> countUnresolvedAlarms(List<Equipment> equipment) {
		return equipmentRepository.countUnresolvedAlarms(equipment.stream().map(Equipment::getId).toList())
			.stream()
			.collect(Collectors.toMap(AlarmCount::getEquipmentId, AlarmCount::getTotal));
	}

}
