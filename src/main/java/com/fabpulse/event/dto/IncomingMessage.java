package com.fabpulse.event.dto;

import java.time.Instant;

/** 從設備介面收到、尚未檢查的訊息；lineId 與 equipmentId 取自訊息來源（例如 MQTT topic）。 */
public record IncomingMessage(String source, String lineId, String equipmentId, byte[] payload, Instant receivedAt) {

}
