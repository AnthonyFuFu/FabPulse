package com.fabpulse.event.service;

import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import java.util.stream.Stream;

import com.fabpulse.event.domain.RejectionReason;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import org.springframework.stereotype.Component;

/** 事件處理的監控指標；標籤只用固定的種類，不放設備代碼。 */
@Component
public class EventMetrics {

	private final Counter received;

	private final Counter databaseErrors;

	private final Map<IngestionResult, Counter> processed = new EnumMap<>(IngestionResult.class);

	private final Map<RejectionReason, Counter> rejected = new EnumMap<>(RejectionReason.class);

	private final Timer processingDuration;

	private final Timer deliveryLag;

	EventMetrics(MeterRegistry registry) {
		received = Counter.builder("fabpulse.mqtt.messages.received").description("從 MQTT 收到的訊息").register(registry);
		databaseErrors = Counter.builder("fabpulse.event.database.errors")
			.description("因為資料庫無法使用而要重試的次數")
			.register(registry);
		// 先建立所有種類，第一次發生時圖表才看得到增加
		for (IngestionResult result : IngestionResult.values()) {
			processed.put(result, Counter.builder("fabpulse.equipment.events.processed")
				.description("處理完成的事件")
				.tag("result", result.name())
				.register(registry));
		}
		for (RejectionReason reason : RejectionReason.values()) {
			rejected.put(reason, Counter.builder("fabpulse.mqtt.messages.rejected")
				.description("無法處理而拒收的訊息")
				.tag("reason", reason.name())
				.register(registry));
		}
		processingDuration = Timer.builder("fabpulse.event.processing.duration")
			.description("處理一筆訊息的時間")
			.serviceLevelObjectives(Stream.of(5, 10, 25, 50, 100, 250, 500, 1_000).map(Duration::ofMillis).toArray(Duration[]::new))
			.register(registry);
		deliveryLag = Timer.builder("fabpulse.event.delivery.lag")
			.description("事件發生到後端收到的時間")
			.serviceLevelObjectives(Stream.of(100, 500, 1_000, 5_000, 10_000, 30_000, 60_000, 300_000, 900_000)
				.map(Duration::ofMillis)
				.toArray(Duration[]::new))
			.register(registry);
	}

	public void received() {
		received.increment();
	}

	public void databaseUnavailable() {
		databaseErrors.increment();
	}

	void processed(IngestionResult result, Duration duration) {
		processed.get(result).increment();
		processingDuration.record(duration);
	}

	void rejected(RejectionReason reason) {
		rejected.get(reason).increment();
	}

	/** 設備的時鐘可能比伺服器快，這時當作沒有延遲。 */
	void delivered(Duration lag) {
		deliveryLag.record(lag.isNegative() ? Duration.ZERO : lag);
	}

}
