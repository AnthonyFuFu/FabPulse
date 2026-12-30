package com.fabpulse.stream;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.fabpulse.alarm.domain.AlarmChanged;
import com.fabpulse.equipment.domain.EquipmentStatusChanged;
import com.fabpulse.loan.domain.LoanChanged;
import com.fabpulse.lot.domain.LotChanged;
import com.fabpulse.stream.StreamConnection.Message;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** 把狀態、警報、批次與借用的改變推送給所有開著網頁的人。 */
@Service
public class StreamService {

	private final Set<StreamConnection> connections = ConcurrentHashMap.newKeySet();

	private final StreamProperties properties;

	StreamService(StreamProperties properties, MeterRegistry registry) {
		this.properties = properties;
		Gauge.builder("fabpulse.stream.connections", connections, Set::size)
			.description("目前的即時推送連線數")
			.register(registry);
	}

	SseEmitter connect() {
		if (connections.size() >= properties.maxConnections()) {
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "即時更新的連線已滿，請稍後再試。");
		}
		var connection = new StreamConnection();
		connections.add(connection);
		connection.start(properties.heartbeat(), () -> connections.remove(connection));
		return connection.emitter();
	}

	@TransactionalEventListener
	void onStatusChanged(EquipmentStatusChanged change) {
		broadcast(new Message("equipment-status", change));
	}

	@TransactionalEventListener
	void onAlarmChanged(AlarmChanged change) {
		broadcast(new Message("alarm", change));
	}

	@TransactionalEventListener
	void onLotChanged(LotChanged change) {
		broadcast(new Message("lot", change));
	}

	@TransactionalEventListener
	void onLoanChanged(LoanChanged change) {
		broadcast(new Message("loan", change));
	}

	/** 推送連線不會自己結束，關閉程式時要主動中斷，否則會等到逾時。 */
	@EventListener(ContextClosedEvent.class)
	void closeAll() {
		connections.forEach(StreamConnection::close);
	}

	private void broadcast(Message message) {
		connections.forEach(connection -> connection.send(message));
	}

}
