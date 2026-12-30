package com.fabpulse.equipment.repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.fabpulse.equipment.domain.Equipment;
import com.fabpulse.equipment.domain.EquipmentStatus;

import jakarta.persistence.criteria.Predicate;

import org.springframework.data.jpa.domain.Specification;
import org.springframework.util.StringUtils;

public final class EquipmentSpecifications {

	private static final char ESCAPE = '\\';

	private EquipmentSpecifications() {
	}

	/** 沒有填的條件不列入篩選；keyword 比對設備代碼與名稱，不分大小寫。 */
	public static Specification<Equipment> matching(EquipmentStatus status, String lineId, String keyword) {
		return (root, query, builder) -> {
			List<Predicate> conditions = new ArrayList<>();
			if (status != null) {
				conditions.add(builder.equal(root.get("currentStatus"), status));
			}
			if (StringUtils.hasText(lineId)) {
				conditions.add(builder.equal(root.get("lineId"), lineId.strip()));
			}
			if (StringUtils.hasText(keyword)) {
				String pattern = "%" + escapeWildcards(keyword.strip().toLowerCase(Locale.ROOT)) + "%";
				conditions.add(builder.or(
						builder.like(builder.lower(root.get("equipmentCode")), pattern, ESCAPE),
						builder.like(builder.lower(root.get("name")), pattern, ESCAPE)));
			}
			return builder.and(conditions);
		};
	}

	private static String escapeWildcards(String text) {
		return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}

}
