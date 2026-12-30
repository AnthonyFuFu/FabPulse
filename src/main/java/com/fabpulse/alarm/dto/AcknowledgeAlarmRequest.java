package com.fabpulse.alarm.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AcknowledgeAlarmRequest(@NotBlank @Size(max = 100) String acknowledgedBy) {

}
