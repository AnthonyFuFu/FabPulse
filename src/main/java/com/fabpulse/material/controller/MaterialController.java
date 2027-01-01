package com.fabpulse.material.controller;

import com.fabpulse.common.dto.PageResponse;
import com.fabpulse.employee.domain.SignedInEmployee;
import com.fabpulse.material.dto.BlockMaterialRequest;
import com.fabpulse.material.dto.MaterialQuery;
import com.fabpulse.material.dto.MaterialResponse;
import com.fabpulse.material.service.MaterialService;

import jakarta.validation.Valid;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/materials")
public class MaterialController {

	private final MaterialService materialService;

	public MaterialController(MaterialService materialService) {
		this.materialService = materialService;
	}

	@GetMapping
	PageResponse<MaterialResponse> search(@Valid MaterialQuery query) {
		return materialService.search(query);
	}

	@GetMapping("/{materialLotId}")
	MaterialResponse get(@PathVariable String materialLotId) {
		return materialService.get(materialLotId);
	}

	@PostMapping("/{materialLotId}/block")
	MaterialResponse block(@PathVariable String materialLotId, @Valid @RequestBody BlockMaterialRequest request,
			@AuthenticationPrincipal SignedInEmployee employee) {
		materialService.block(materialLotId, request, employee.label());
		return materialService.get(materialLotId);
	}

}
