package com.fabpulse.event.service;

import java.time.Instant;
import java.util.Optional;

/** 設備訊息的接收端；加入其他設備介面時各自實作。 */
public interface MessageReceiver {

	/** 從何時起持續正常接收並處理訊息；連線或資料庫中斷時是空的。 */
	Optional<Instant> receivingSince();

}
