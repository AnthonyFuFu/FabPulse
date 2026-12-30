package com.fabpulse.stream;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** 一個瀏覽器的連線；各自排隊傳送，網路慢的瀏覽器不會拖慢事件處理與其他人。 */
class StreamConnection {

	private static final int MAX_WAITING = 100;

	private static final long RECONNECT_MILLIS = 3_000;

	private final SseEmitter emitter = new SseEmitter(0L);

	private final BlockingQueue<Message> waiting = new ArrayBlockingQueue<>(MAX_WAITING);

	private volatile Thread sender;

	/** 開始傳送，直到連線中斷或關閉；closed 一定會執行一次。 */
	void start(Duration heartbeat, Runnable closed) {
		sender = Thread.ofVirtual().name("sse-sender").unstarted(() -> {
			try {
				sendAll(heartbeat);
			}
			finally {
				closed.run();
			}
		});
		emitter.onCompletion(sender::interrupt);
		emitter.onError(failure -> sender.interrupt());
		sender.start();
	}

	/** 累積太多還沒送出時直接關閉；瀏覽器重新連線後會重新查詢，不會漏掉資料。 */
	void send(Message message) {
		if (!waiting.offer(message)) {
			close();
		}
	}

	void close() {
		sender.interrupt();
	}

	SseEmitter emitter() {
		return emitter;
	}

	private void sendAll(Duration heartbeat) {
		try {
			emitter.send(SseEmitter.event().name("connected").reconnectTime(RECONNECT_MILLIS).data("{}"));
			while (true) {
				Message message = waiting.poll(heartbeat.toMillis(), TimeUnit.MILLISECONDS);
				// 定期送出註解，才能發現已經離開的瀏覽器，也避免代理伺服器因為閒置而斷線
				emitter.send(message == null ? SseEmitter.event().comment("keep-alive")
						: SseEmitter.event().name(message.name()).data(message.data()));
			}
		}
		catch (InterruptedException exception) {
			emitter.complete();
		}
		catch (IOException | IllegalStateException exception) {
			// 瀏覽器已經離開，由伺服器負責收尾
		}
	}

	record Message(String name, Object data) {

	}

}
