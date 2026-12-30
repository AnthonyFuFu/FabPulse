package com.fabpulse.statistics.controller;

import com.fabpulse.statistics.dto.DashboardResponse;
import com.fabpulse.statistics.dto.EquipmentMetricsResponse;
import com.fabpulse.statistics.dto.LoanUsageResponse;
import com.fabpulse.statistics.dto.MonitoringQuery;
import com.fabpulse.statistics.dto.MonitoringResponse;
import com.fabpulse.statistics.dto.ReadingsResponse;
import com.fabpulse.statistics.dto.TimeRangeQuery;
import com.fabpulse.statistics.dto.WipResponse;
import com.fabpulse.statistics.service.DashboardService;
import com.fabpulse.statistics.service.EquipmentStatisticsService;
import com.fabpulse.statistics.service.LoanUsageService;
import com.fabpulse.statistics.service.MonitoringService;
import com.fabpulse.statistics.service.WipService;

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

	private final WipService wipService;

	private final LoanUsageService loanUsageService;

	private final MonitoringService monitoringService;

	public StatisticsController(DashboardService dashboardService,
			EquipmentStatisticsService equipmentStatisticsService, WipService wipService,
			LoanUsageService loanUsageService, MonitoringService monitoringService) {
		this.dashboardService = dashboardService;
		this.equipmentStatisticsService = equipmentStatisticsService;
		this.wipService = wipService;
		this.loanUsageService = loanUsageService;
		this.monitoringService = monitoringService;
	}

	@GetMapping("/dashboard")
	DashboardResponse dashboard() {
		return dashboardService.summary();
	}

	@GetMapping("/monitoring")
	MonitoringResponse monitoring(@Valid MonitoringQuery query) {
		return monitoringService.summary(query);
	}

	@GetMapping("/wip")
	WipResponse wip(@Valid TimeRangeQuery query) {
		return wipService.summary(query);
	}

	@GetMapping("/loan-usage")
	LoanUsageResponse loanUsage(@Valid TimeRangeQuery query) {
		return loanUsageService.summary(query);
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
