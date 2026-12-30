package com.fabpulse.event.mqtt;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.fabpulse.event.dto.IncomingMessage;
import com.fabpulse.event.service.EventIngestionService;
import com.fabpulse.event.service.EventMetrics;
import com.fabpulse.event.service.MessageReceiver;
import com.hivemq.client.mqtt.MqttGlobalPublishFilter;
import com.hivemq.client.mqtt.datatypes.MqttQos;
import com.hivemq.client.mqtt.mqtt5.Mqtt5AsyncClient;
import com.hivemq.client.mqtt.mqtt5.Mqtt5Client;
import com.hivemq.client.mqtt.mqtt5.message.publish.Mqtt5Publish;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;

/**
 * 從 MQTT Broker 接收設備事件，交給 {@link EventIngestionService} 處理。
 *
 * <p>
 * 事件存進資料庫後才向 Broker 確認（QoS 1），所以後端重啟或資料庫中斷都不會遺失訊息；重送的訊息靠 eventId 去重。
 * 只用一個執行緒依序處理，保留訊息抵達的順序。
 */
@Component
class MqttEventSubscriber implements SmartLifecycle, MessageReceiver {

	private static final Logger log = LoggerFactory.getLogger(MqttEventSubscriber.class);

	private final MqttProperties properties;

	private final EventIngestionService ingestionService;

	private final Clock clock;

	private final EventMetrics metrics;

	private Mqtt5AsyncClient client;

	private ExecutorService worker;

	private volatile boolean running;

	private volatile Instant receivingSince;

	MqttEventSubscriber(MqttProperties properties, EventIngestionService ingestionService, Clock clock,
			EventMetrics metrics, MeterRegistry registry) {
		this.properties = properties;
		this.ingestionService = ingestionService;
		this.clock = clock;
		this.metrics = metrics;
		Gauge.builder("fabpulse.mqtt.connected", () -> isConnected() ? 1 : 0)
			.description("是否已連上 MQTT Broker")
			.register(registry);
	}

	@Override
	public void start() {
		running = true;
		worker = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("mqtt-events").factory());
		client = createClient();
		// 必須在連線前註冊：Broker 恢復 session 後會立刻送出暫存的訊息
		client.publishes(MqttGlobalPublishFilter.ALL, this::handle, worker, true);
		client.connectWith()
			.cleanStart(false)
			.sessionExpiryInterval(properties.sessionExpiry().toSeconds())
			.restrictions()
			.receiveMaximum(properties.receiveMaximum())
			.applyRestrictions()
			.send();
	}

	@Override
	public void stop() {
		running = false;
		worker.shutdownNow();
		if (isConnected()) {
			try {
				client.disconnectWith()
					.sessionExpiryInterval(properties.sessionExpiry().toSeconds())
					.send()
					.get(5, TimeUnit.SECONDS);
			}
			catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
			}
			catch (Exception exception) {
				log.warn("MQTT disconnect failed: {}", exception.toString());
			}
		}
	}

	@Override
	public boolean isRunning() {
		return running;
	}

	@Override
	public Optional<Instant> receivingSince() {
		return Optional.ofNullable(receivingSince);
	}

	boolean isConnected() {
		return client != null && client.getState().isConnected();
	}

	private Mqtt5AsyncClient createClient() {
		var builder = Mqtt5Client.builder()
			.identifier(properties.clientId())
			.serverHost(properties.host())
			.serverPort(properties.port())
			.automaticReconnect()
			.initialDelay(1, TimeUnit.SECONDS)
			.maxDelay(10, TimeUnit.SECONDS)
			.applyAutomaticReconnect()
			.addConnectedListener(context -> subscribe())
			.addDisconnectedListener(context -> {
				receivingSince = null;
				if (running) {
					log.warn("MQTT disconnected, reconnecting: {}", context.getCause().toString());
				}
			});
		if (properties.hasCredentials()) {
			builder.simpleAuth()
				.username(properties.username())
				.password(properties.password().getBytes(StandardCharsets.UTF_8))
				.applySimpleAuth();
		}
		return builder.buildAsync();
	}

	private void subscribe() {
		client.subscribeWith()
			.topicFilter(EquipmentTopic.FILTER)
			.qos(MqttQos.AT_LEAST_ONCE)
			.send()
			.whenComplete((ack, failure) -> {
				if (failure == null) {
					receivingSince = clock.instant();
					log.info("MQTT connected to {}:{}, subscribed {}", properties.host(), properties.port(),
							EquipmentTopic.FILTER);
				}
				else {
					log.error("MQTT subscribe failed", failure);
				}
			});
	}

	private void handle(Mqtt5Publish publish) {
		metrics.received();
		String topic = publish.getTopic().toString();
		EquipmentTopic equipment = EquipmentTopic.parse(topic);
		var incoming = new IncomingMessage(topic, equipment.lineId(), equipment.equipmentId(),
				publish.getPayloadAsBytes(), clock.instant());
		if (ingestUntilDatabaseAvailable(incoming)) {
			publish.acknowledge();
		}
	}

	/** 資料庫中斷時停在同一筆重試；回傳 false 表示程式正在關閉，訊息留給 Broker 重送。 */
	private boolean ingestUntilDatabaseAvailable(IncomingMessage incoming) {
		while (running) {
			try {
				ingestionService.ingest(incoming);
				if (receivingSince == null && isConnected()) {
					receivingSince = clock.instant();
				}
				return true;
			}
			catch (DataAccessException | TransactionException exception) {
				receivingSince = null;
				metrics.databaseUnavailable();
				log.warn("Database unavailable, retrying message from {}: {}", incoming.source(),
						exception.getMostSpecificCause().toString());
				if (!waitBeforeRetry()) {
					return false;
				}
			}
			catch (RuntimeException exception) {
				// 程式錯誤重試也不會成功，略過這一筆才不會卡住後面的訊息
				log.error("Failed to process message from {}, skipped", incoming.source(), exception);
				return true;
			}
		}
		return false;
	}

	private boolean waitBeforeRetry() {
		try {
			Thread.sleep(properties.retryDelay());
			return true;
		}
		catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

}
