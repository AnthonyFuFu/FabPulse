package com.fabpulse.equipment.controller;

import java.util.List;

import com.fabpulse.equipment.service.EquipmentService;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LineController {

	private final EquipmentService equipmentService;

	public LineController(EquipmentService equipmentService) {
		this.equipmentService = equipmentService;
	}

	@GetMapping("/api/v1/lines")
	List<String> lines() {
		return equipmentService.findLineIds();
	}

}
