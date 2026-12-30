package com.fabpulse.lot.dto;

import java.util.Map;
import java.util.Optional;

/** 設備開始或完成一個批次時回報的內容。 */
public record LotReport(String lotId, int stepNo, String recipe) {

	private static final int MAX_LENGTH = 50;

	/** 欄位不完整時是空的。 */
	public static Optional<LotReport> from(Map<String, Object> data) {
		if (data != null && data.get("lotId") instanceof String lotId && isValid(lotId)
				&& data.get("stepNo") instanceof Integer stepNo && data.get("recipe") instanceof String recipe
				&& isValid(recipe)) {
			return Optional.of(new LotReport(lotId, stepNo, recipe));
		}
		return Optional.empty();
	}

	private static boolean isValid(String text) {
		return !text.isBlank() && text.length() <= MAX_LENGTH;
	}

}
