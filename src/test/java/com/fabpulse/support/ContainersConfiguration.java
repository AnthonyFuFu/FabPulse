package com.fabpulse.support;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.List;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

@TestConfiguration(proxyBeanMethods = false)
public class ContainersConfiguration {

	@Bean
	@ServiceConnection
	PostgreSQLContainer postgres() {
		// 第一次啟動時自動執行 fabpulse.sql，與實際使用的資料庫相同
		return new PostgreSQLContainer("postgres:18-alpine")
			.withCopyFileToContainer(MountableFile.forHostPath("fabpulse.sql"), "/docker-entrypoint-initdb.d/fabpulse.sql");
	}

	@Bean
	GenericContainer<?> mosquitto() throws IOException {
		var container = new GenericContainer<>("eclipse-mosquitto:2.1-alpine")
			.withCopyFileToContainer(MountableFile.forClasspathResource("mosquitto.conf"),
					"/mosquitto/config/mosquitto.conf")
			.waitingFor(Wait.forListeningPort());
		// 固定對外的埠號，測試重新啟動 Broker 後位址才不會改變
		container.setPortBindings(List.of(freePort() + ":1883"));
		container.addExposedPort(1883);
		return container;
	}

	@Bean
	DynamicPropertyRegistrar mqttProperties(GenericContainer<?> mosquitto) {
		return registry -> {
			registry.add("fabpulse.mqtt.host", mosquitto::getHost);
			registry.add("fabpulse.mqtt.port", () -> mosquitto.getMappedPort(1883));
			registry.add("fabpulse.mqtt.retry-delay", () -> "200ms");
		};
	}

	private static int freePort() throws IOException {
		try (ServerSocket socket = new ServerSocket(0)) {
			return socket.getLocalPort();
		}
	}

}
