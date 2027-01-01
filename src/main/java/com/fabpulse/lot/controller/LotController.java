package com.fabpulse.lot.controller;

import java.util.List;

import com.fabpulse.common.dto.PageResponse;
import com.fabpulse.employee.domain.SignedInEmployee;
import com.fabpulse.lot.dto.DisposeLotRequest;
import com.fabpulse.lot.dto.LotQuery;
import com.fabpulse.lot.dto.LotResponse;
import com.fabpulse.lot.dto.LotStepResponse;
import com.fabpulse.lot.dto.ReleaseLotRequest;
import com.fabpulse.lot.dto.ReworkResponse;
import com.fabpulse.lot.service.LotService;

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
@RequestMapping("/api/v1/lots")
public class LotController {

	private final LotService lotService;

	public LotController(LotService lotService) {
		this.lotService = lotService;
	}

	@GetMapping
	PageResponse<LotResponse> search(@Valid LotQuery query) {
		return lotService.search(query);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	LotResponse release(@Valid @RequestBody ReleaseLotRequest request, @AuthenticationPrincipal SignedInEmployee employee) {
		lotService.release(request, employee.label());
		return lotService.get(request.lotId());
	}

	@GetMapping("/{lotId}")
	LotResponse get(@PathVariable String lotId) {
		return lotService.get(lotId);
	}

	@GetMapping("/{lotId}/steps")
	List<LotStepResponse> steps(@PathVariable String lotId) {
		return lotService.steps(lotId);
	}

	@GetMapping("/{lotId}/reworks")
	List<ReworkResponse> reworks(@PathVariable String lotId) {
		return lotService.reworks(lotId);
	}

	@PostMapping("/{lotId}/dispose")
	LotResponse dispose(@PathVariable String lotId, @Valid @RequestBody DisposeLotRequest request,
			@AuthenticationPrincipal SignedInEmployee employee) {
		lotService.dispose(lotId, request, employee.label());
		return lotService.get(lotId);
	}

}
