package com.fabpulse.event.mqtt;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

@Component
class MqttHealthIndicator implements HealthIndicator {

	private final MqttEventSubscriber subscriber;

	MqttHealthIndicator(MqttEventSubscriber subscriber) {
		this.subscriber = subscriber;
	}

	@Override
	public Health health() {
		return subscriber.isConnected() ? Health.up().build() : Health.down().build();
	}

}
