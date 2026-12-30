package com.fabpulse.equipment.controller;

import com.fabpulse.common.dto.PageQuery;
import com.fabpulse.common.dto.PageResponse;
import com.fabpulse.equipment.dto.EquipmentQuery;
import com.fabpulse.equipment.dto.EquipmentResponse;
import com.fabpulse.equipment.dto.StatusHistoryResponse;
import com.fabpulse.equipment.service.EquipmentService;
import com.fabpulse.equipment.service.EquipmentStatusService;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/equipment")
public class EquipmentController {

	private final EquipmentService equipmentService;

	private final EquipmentStatusService equipmentStatusService;

	public EquipmentController(EquipmentService equipmentService, EquipmentStatusService equipmentStatusService) {
		this.equipmentService = equipmentService;
		this.equipmentStatusService = equipmentStatusService;
	}

	@GetMapping
	PageResponse<EquipmentResponse> search(@Valid EquipmentQuery query) {
		return equipmentService.search(query);
	}

	@GetMapping("/{equipmentId}")
	EquipmentResponse get(@PathVariable String equipmentId) {
		return equipmentService.get(equipmentId);
	}

	@GetMapping("/{equipmentId}/status-history")
	PageResponse<StatusHistoryResponse> statusHistory(@PathVariable String equipmentId, @Valid PageQuery query) {
		return equipmentStatusService.findHistory(equipmentId, query);
	}

}
