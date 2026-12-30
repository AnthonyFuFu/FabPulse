package com.fabpulse.statistics.service;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;

import com.fabpulse.loan.domain.LoanPurpose;
import com.fabpulse.statistics.dto.LoanUsageResponse;
import com.fabpulse.statistics.dto.LoanUsageResponse.DepartmentUsage;
import com.fabpulse.statistics.dto.TimeRangeQuery;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 各部門借用設備的時間，以及借用占全部設備時間的比例。 */
@Service
@Transactional(readOnly = true)
public class LoanUsageService {

	private final JdbcClient jdbc;

	private final Clock clock;

	public LoanUsageService(JdbcClient jdbc, Clock clock) {
		this.jdbc = jdbc;
		this.clock = clock;
	}

	public LoanUsageResponse summary(TimeRangeQuery query) {
		TimeRange range = TimeRange.of(query, clock.instant());
		List<Usage> usages = jdbc.sql("""
				SELECT d.name, l.purpose, count(*) AS loans,
				       sum(extract(epoch FROM least(coalesce(l.returned_at, :to), :to) - greatest(l.started_at, :from)))::bigint
				           AS seconds
				FROM equipment_loan l JOIN department d ON d.code = l.department_code
				WHERE l.started_at < :to AND (l.returned_at IS NULL OR l.returned_at > :from)
				GROUP BY d.name, l.purpose
				""")
			.param("from", range.from().atOffset(ZoneOffset.UTC))
			.param("to", range.to().atOffset(ZoneOffset.UTC))
			.query((row, number) -> new Usage(row.getString("name"),
					LoanPurpose.valueOf(row.getString("purpose")).isMaintenance(), row.getLong("loans"),
					row.getLong("seconds")))
			.list();
		long equipmentTotal = jdbc.sql("SELECT count(*) FROM equipment").query(Long.class).single();
		return new LoanUsageResponse(range.from(), range.to(), equipmentTotal * range.length().toSeconds(),
				usages.stream().filter(usage -> !usage.maintenance()).mapToLong(Usage::seconds).sum(),
				usages.stream().filter(Usage::maintenance).mapToLong(Usage::seconds).sum(), byDepartment(usages));
	}

	/** 借用時間長的在前。 */
	private static List<DepartmentUsage> byDepartment(List<Usage> usages) {
		return usages.stream()
			.map(Usage::department)
			.distinct()
			.map(name -> new DepartmentUsage(name,
					usages.stream().filter(usage -> usage.department().equals(name)).mapToLong(Usage::loans).sum(),
					usages.stream().filter(usage -> usage.department().equals(name)).mapToLong(Usage::seconds).sum()))
			.sorted((a, b) -> Long.compare(b.seconds(), a.seconds()))
			.toList();
	}

	private record Usage(String department, boolean maintenance, long loans, long seconds) {

	}

}
