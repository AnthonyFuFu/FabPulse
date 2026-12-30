package com.fabpulse.equipment.controller;

import com.fabpulse.common.dto.PageResponse;
import com.fabpulse.equipment.dto.EquipmentQuery;
import com.fabpulse.equipment.dto.EquipmentResponse;
import com.fabpulse.equipment.service.EquipmentService;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/equipment")
public class EquipmentController {

	private final EquipmentService equipmentService;

	public EquipmentController(EquipmentService equipmentService) {
		this.equipmentService = equipmentService;
	}

	@GetMapping
	PageResponse<EquipmentResponse> search(@Valid EquipmentQuery query) {
		return equipmentService.search(query);
	}

	@GetMapping("/{equipmentId}")
	EquipmentResponse get(@PathVariable String equipmentId) {
		return equipmentService.get(equipmentId);
	}

}
