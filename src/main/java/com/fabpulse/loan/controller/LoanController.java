package com.fabpulse.loan.controller;

import java.util.List;

import com.fabpulse.common.dto.PageResponse;
import com.fabpulse.employee.domain.SignedInEmployee;
import com.fabpulse.loan.dto.DepartmentResponse;
import com.fabpulse.loan.dto.LoanActionRequest;
import com.fabpulse.loan.dto.LoanImpact;
import com.fabpulse.loan.dto.LoanLogResponse;
import com.fabpulse.loan.dto.LoanQuery;
import com.fabpulse.loan.dto.LoanRequest;
import com.fabpulse.loan.dto.LoanResponse;
import com.fabpulse.loan.service.LoanQueryService;
import com.fabpulse.loan.service.LoanService;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class LoanController {

	private final LoanService loanService;

	private final LoanQueryService loanQueryService;

	public LoanController(LoanService loanService, LoanQueryService loanQueryService) {
		this.loanService = loanService;
		this.loanQueryService = loanQueryService;
	}

	@GetMapping("/departments")
	List<DepartmentResponse> departments() {
		return loanQueryService.departments();
	}

	@GetMapping("/equipment/{equipmentId}/loan-impact")
	LoanImpact impact(@PathVariable String equipmentId) {
		return loanQueryService.impact(equipmentId);
	}

	@GetMapping("/loans")
	PageResponse<LoanResponse> search(@Valid LoanQuery query) {
		return loanQueryService.search(query);
	}

	@GetMapping("/loans/{loanId}")
	LoanResponse get(@PathVariable long loanId) {
		return loanQueryService.get(loanId);
	}

	@GetMapping("/loans/{loanId}/logs")
	List<LoanLogResponse> logs(@PathVariable long loanId) {
		return loanQueryService.logs(loanId);
	}

	@PostMapping("/loans")
	@ResponseStatus(HttpStatus.CREATED)
	LoanResponse request(@Valid @RequestBody LoanRequest request, @AuthenticationPrincipal SignedInEmployee employee) {
		return loanQueryService.get(loanService.request(request, employee.label()));
	}

	@PostMapping("/loans/{loanId}/actions")
	LoanResponse act(@PathVariable long loanId, @Valid @RequestBody LoanActionRequest request,
			@AuthenticationPrincipal SignedInEmployee employee) {
		loanService.act(loanId, request, employee.label());
		return loanQueryService.get(loanId);
	}

}
