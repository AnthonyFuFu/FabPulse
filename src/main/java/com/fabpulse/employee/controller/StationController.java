package com.fabpulse.employee.controller;

import com.fabpulse.employee.dto.StationsResponse;
import com.fabpulse.employee.service.StationService;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class StationController {

	private final StationService stationService;

	public StationController(StationService stationService) {
		this.stationService = stationService;
	}

	@GetMapping("/api/v1/stations")
	StationsResponse stations() {
		return stationService.stations();
	}

}
