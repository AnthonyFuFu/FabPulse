package com.fabpulse.lot.dto;

import java.util.Map;
import java.util.Optional;

/** 設備開始或完成一個批次時回報的內容；沒有使用原料的步驟，materialLotId 是 null。 */
public record LotReport(String lotId, int stepNo, String recipe, String materialLotId) {

	private static final int MAX_LENGTH = 50;

	/** 欄位不完整時是空的。 */
	public static Optional<LotReport> from(Map<String, Object> data) {
		if (data != null && data.get("lotId") instanceof String lotId && isValid(lotId)
				&& data.get("stepNo") instanceof Integer stepNo && data.get("recipe") instanceof String recipe
				&& isValid(recipe) && isMaterial(data.get("materialLotId"))) {
			return Optional.of(new LotReport(lotId, stepNo, recipe, (String) data.get("materialLotId")));
		}
		return Optional.empty();
	}

	private static boolean isMaterial(Object value) {
		return value == null || value instanceof String text && isValid(text);
	}

	private static boolean isValid(String text) {
		return !text.isBlank() && text.length() <= MAX_LENGTH;
	}

}
