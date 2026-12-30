package com.fabpulse.statistics.service;

import jakarta.validation.constraints.Min;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("fabpulse.wip")
public record WipProperties(@Min(1) int bottleneckLimit) {

}
