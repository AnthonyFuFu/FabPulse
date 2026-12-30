package com.fabpulse.alarm.repository;

import java.util.ArrayList;
import java.util.List;

import com.fabpulse.alarm.domain.Alarm;
import com.fabpulse.alarm.dto.AlarmQuery;

import jakarta.persistence.criteria.Predicate;

import org.springframework.data.jpa.domain.Specification;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

public final class AlarmSpecifications {

	private AlarmSpecifications() {
	}

	/** 沒有填的條件不列入篩選；時間範圍包含 from，不包含 to。 */
	public static Specification<Alarm> matching(AlarmQuery query) {
		return (root, criteria, builder) -> {
			List<Predicate> conditions = new ArrayList<>();
			if (StringUtils.hasText(query.equipmentId())) {
				conditions.add(builder.equal(root.get("equipment").get("equipmentCode"), query.equipmentId().strip()));
			}
			if (!CollectionUtils.isEmpty(query.status())) {
				conditions.add(root.get("status").in(query.status()));
			}
			if (query.severity() != null) {
				conditions.add(builder.equal(root.get("severity"), query.severity()));
			}
			if (query.alarmType() != null) {
				conditions.add(builder.equal(root.get("alarmType"), query.alarmType()));
			}
			if (query.from() != null) {
				conditions.add(builder.greaterThanOrEqualTo(root.get("openedAt"), query.from()));
			}
			if (query.to() != null) {
				conditions.add(builder.lessThan(root.get("openedAt"), query.to()));
			}
			return builder.and(conditions);
		};
	}

}
