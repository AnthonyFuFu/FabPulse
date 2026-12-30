package com.fabpulse.alarm.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResolveAlarmRequest(@NotBlank @Size(max = 100) String resolvedBy,
		@NotBlank @Size(max = 500) String resolutionNote) {

}
