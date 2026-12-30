package com.fabpulse.equipment.service;

import com.fabpulse.common.dto.PageResponse;
import com.fabpulse.common.exception.ResourceNotFoundException;
import com.fabpulse.equipment.domain.Equipment;
import com.fabpulse.equipment.dto.EquipmentQuery;
import com.fabpulse.equipment.dto.EquipmentResponse;
import com.fabpulse.equipment.repository.EquipmentRepository;
import com.fabpulse.equipment.repository.EquipmentSpecifications;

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
		return PageResponse.from(equipmentRepository.findAll(condition, query.toPageable()), EquipmentResponse::from);
	}

	public EquipmentResponse get(String equipmentCode) {
		return EquipmentResponse.from(require(equipmentCode));
	}

	public Equipment require(String equipmentCode) {
		return equipmentRepository.findByEquipmentCode(equipmentCode)
			.orElseThrow(() -> new ResourceNotFoundException("找不到設備 " + equipmentCode));
	}

}
