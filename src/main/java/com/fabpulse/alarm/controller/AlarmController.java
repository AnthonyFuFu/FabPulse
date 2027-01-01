package com.fabpulse.alarm.controller;

import com.fabpulse.alarm.dto.AlarmQuery;
import com.fabpulse.alarm.dto.AlarmResponse;
import com.fabpulse.alarm.dto.ResolveAlarmRequest;
import com.fabpulse.alarm.service.AlarmService;
import com.fabpulse.common.dto.PageResponse;
import com.fabpulse.employee.domain.SignedInEmployee;

import jakarta.validation.Valid;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/alarms")
public class AlarmController {

	private final AlarmService alarmService;

	public AlarmController(AlarmService alarmService) {
		this.alarmService = alarmService;
	}

	@GetMapping
	PageResponse<AlarmResponse> search(@Valid AlarmQuery query) {
		return alarmService.search(query);
	}

	@GetMapping("/{alarmId}")
	AlarmResponse get(@PathVariable Long alarmId) {
		return alarmService.get(alarmId);
	}

	@PostMapping("/{alarmId}/acknowledge")
	AlarmResponse acknowledge(@PathVariable Long alarmId, @AuthenticationPrincipal SignedInEmployee employee) {
		return alarmService.acknowledge(alarmId, employee.label());
	}

	@PostMapping("/{alarmId}/resolve")
	AlarmResponse resolve(@PathVariable Long alarmId, @Valid @RequestBody ResolveAlarmRequest request,
			@AuthenticationPrincipal SignedInEmployee employee) {
		return alarmService.resolve(alarmId, request, employee.label());
	}

}
