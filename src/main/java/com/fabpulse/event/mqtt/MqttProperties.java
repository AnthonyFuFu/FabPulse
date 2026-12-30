package com.fabpulse.event.mqtt;

import java.time.Duration;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("fabpulse.mqtt")
public record MqttProperties(
		@NotBlank String host,
		@Min(1) @Max(65_535) int port,
		String username,
		String password,
		@NotBlank String clientId,
		@NotNull Duration sessionExpiry,
		@Min(1) @Max(65_535) int receiveMaximum,
		@NotNull Duration retryDelay) {

	boolean hasCredentials() {
		return StringUtils.hasText(username);
	}

	/** record 預設的 toString 會印出密碼。 */
	@Override
	public String toString() {
		return "MqttProperties[%s:%d, clientId=%s]".formatted(host, port, clientId);
	}

}
