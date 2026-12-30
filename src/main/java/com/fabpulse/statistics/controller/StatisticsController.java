package com.fabpulse.statistics.controller;

import com.fabpulse.statistics.dto.DashboardResponse;
import com.fabpulse.statistics.dto.EquipmentMetricsResponse;
import com.fabpulse.statistics.dto.ReadingsResponse;
import com.fabpulse.statistics.dto.TimeRangeQuery;
import com.fabpulse.statistics.service.DashboardService;
import com.fabpulse.statistics.service.EquipmentStatisticsService;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class StatisticsController {

	private final DashboardService dashboardService;

	private final EquipmentStatisticsService equipmentStatisticsService;

	public StatisticsController(DashboardService dashboardService,
			EquipmentStatisticsService equipmentStatisticsService) {
		this.dashboardService = dashboardService;
		this.equipmentStatisticsService = equipmentStatisticsService;
	}

	@GetMapping("/dashboard")
	DashboardResponse dashboard() {
		return dashboardService.summary();
	}

	@GetMapping("/equipment/{equipmentId}/metrics")
	EquipmentMetricsResponse metrics(@PathVariable String equipmentId, @Valid TimeRangeQuery query) {
		return equipmentStatisticsService.metrics(equipmentId, query);
	}

	@GetMapping("/equipment/{equipmentId}/readings")
	ReadingsResponse readings(@PathVariable String equipmentId, @Valid TimeRangeQuery query) {
		return equipmentStatisticsService.readings(equipmentId, query);
	}

}
