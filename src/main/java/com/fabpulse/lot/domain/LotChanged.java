package com.fabpulse.lot.domain;

/** 批次進度改變的通知；交易成功後才送給即時推送與監控。 */
public record LotChanged(String lotId, LotStatus status, HoldReason holdReason) {

	public static LotChanged from(Lot lot) {
		return new LotChanged(lot.getLotCode(), lot.getStatus(), lot.getHoldReason());
	}

}
