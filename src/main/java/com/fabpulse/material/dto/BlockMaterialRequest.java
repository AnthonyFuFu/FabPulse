package com.fabpulse.material.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record BlockMaterialRequest(@NotBlank @Size(max = 100) String blockedBy, @NotBlank @Size(max = 500) String reason) {

}
