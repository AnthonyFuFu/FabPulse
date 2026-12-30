package com.fabpulse.stream;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
public class StreamController {

	private final StreamService streamService;

	public StreamController(StreamService streamService) {
		this.streamService = streamService;
	}

	@GetMapping(path = "/api/v1/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	ResponseEntity<SseEmitter> stream() {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			// 讓 nginx 收到就轉送，不要先暫存
			.header("X-Accel-Buffering", "no")
			.body(streamService.connect());
	}

}
