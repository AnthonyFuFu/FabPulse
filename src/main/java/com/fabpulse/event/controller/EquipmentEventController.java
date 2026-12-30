package com.fabpulse.event.controller;

import com.fabpulse.common.dto.PageResponse;
import com.fabpulse.event.dto.EventQuery;
import com.fabpulse.event.dto.EventResponse;
import com.fabpulse.event.service.EventQueryService;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class EquipmentEventController {

	private final EventQueryService eventQueryService;

	public EquipmentEventController(EventQueryService eventQueryService) {
		this.eventQueryService = eventQueryService;
	}

	@GetMapping("/api/v1/equipment/{equipmentId}/events")
	PageResponse<EventResponse> findByEquipment(@PathVariable String equipmentId, @Valid EventQuery query) {
		return eventQueryService.findByEquipment(equipmentId, query);
	}

}
