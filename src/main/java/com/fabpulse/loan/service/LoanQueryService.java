package com.fabpulse.loan.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.fabpulse.common.dto.PageResponse;
import com.fabpulse.common.exception.ResourceNotFoundException;
import com.fabpulse.equipment.service.EquipmentService;
import com.fabpulse.loan.domain.LoanPurpose;
import com.fabpulse.loan.domain.LoanStatus;
import com.fabpulse.loan.dto.DepartmentResponse;
import com.fabpulse.loan.dto.LoanImpact;
import com.fabpulse.loan.dto.LoanLogResponse;
import com.fabpulse.loan.dto.LoanQuery;
import com.fabpulse.loan.dto.LoanResponse;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

/** 設備借用的查詢；都要合併部門與設備名稱，直接寫 SQL。 */
@Service
@Transactional(readOnly = true)
public class LoanQueryService {

	private static final String FROM_LOAN = """
			 FROM equipment_loan l
			 JOIN equipment e ON e.id = l.equipment_id
			 JOIN equipment_group g ON g.code = split_part(e.equipment_code, '-', 1)
			 JOIN department owner ON owner.code = g.department_code
			 JOIN department borrower ON borrower.code = l.department_code
			""";

	private static final String SELECT_LOAN = """
			SELECT l.*, e.equipment_code, e.name AS equipment_name, owner.name AS owner_name, borrower.name AS borrower_name
			""" + FROM_LOAN;

	/** 先列出設備還沒歸還的，再來是等待核准與已核准的，最後是結束的。 */
	private static final String ORDER = """
			 ORDER BY CASE l.status WHEN 'IN_USE' THEN 0 WHEN 'QUALIFYING' THEN 0 WHEN 'REQUESTED' THEN 1
			                        WHEN 'APPROVED' THEN 2 ELSE 3 END,
			          l.planned_start DESC, l.id DESC
			 LIMIT :size OFFSET :offset
			""";

	private final EquipmentService equipmentService;

	private final JdbcClient jdbc;

	private final Clock clock;

	public LoanQueryService(EquipmentService equipmentService, JdbcClient jdbc, Clock clock) {
		this.equipmentService = equipmentService;
		this.jdbc = jdbc;
		this.clock = clock;
	}

	public PageResponse<LoanResponse> search(LoanQuery query) {
		Map<String, Object> params = new HashMap<>();
		String where = conditions(query, params);
		long total = jdbc.sql("SELECT count(*)" + FROM_LOAN + where).params(params).query(Long.class).single();
		Instant now = clock.instant();
		List<LoanResponse> items = jdbc.sql(SELECT_LOAN + where + ORDER)
			.params(params)
			.param("size", query.size())
			.param("offset", (long) query.page() * query.size())
			.query((row, number) -> toLoan(row, now))
			.list();
		return new PageResponse<>(items, query.page(), query.size(), total, (int) Math.ceilDiv(total, query.size()));
	}

	public LoanResponse get(long loanId) {
		Instant now = clock.instant();
		return jdbc.sql(SELECT_LOAN + " WHERE l.id = :id")
			.param("id", loanId)
			.query((row, number) -> toLoan(row, now))
			.optional()
			.orElseThrow(() -> new ResourceNotFoundException("找不到借用紀錄 " + loanId));
	}

	public List<LoanLogResponse> logs(long loanId) {
		get(loanId);
		return jdbc.sql("SELECT action, operator, note, acted_at FROM equipment_loan_log WHERE loan_id = :id ORDER BY id")
			.param("id", loanId)
			.query((row, number) -> new LoanLogResponse(row.getString("action"), row.getString("operator"),
					row.getString("note"), instant(row, "acted_at")))
			.list();
	}

	public List<DepartmentResponse> departments() {
		return jdbc.sql("""
				SELECT d.code, d.name,
				       array_remove(array_agg(e.equipment_code ORDER BY e.equipment_code), NULL) AS equipment_codes
				FROM department d
				LEFT JOIN equipment_group g ON g.department_code = d.code
				LEFT JOIN equipment e ON split_part(e.equipment_code, '-', 1) = g.code
				GROUP BY d.code, d.name
				ORDER BY d.code
				""")
			.query((row, number) -> new DepartmentResponse(row.getString("code"), row.getString("name"),
					List.of((String[]) row.getArray("equipment_codes").getArray())))
			.list();
	}

	public LoanImpact impact(String equipmentCode) {
		equipmentService.require(equipmentCode);
		return jdbc.sql("""
				SELECT g.name,
				       (SELECT count(*) FROM equipment o
				        WHERE split_part(o.equipment_code, '-', 1) = g.code AND o.equipment_code <> :equipmentCode
				          AND o.current_status IN ('RUN', 'IDLE')
				          AND NOT EXISTS (SELECT 1 FROM equipment_loan l
				                          WHERE l.equipment_id = o.id AND l.status IN ('IN_USE', 'QUALIFYING'))) AS other_available,
				       (SELECT count(*) FROM lot JOIN process_step p ON p.step_no = lot.current_step_no
				        WHERE lot.status = 'WAITING' AND p.equipment_group = g.code) AS lots_waiting
				FROM equipment_group g WHERE g.code = split_part(:equipmentCode, '-', 1)
				""")
			.param("equipmentCode", equipmentCode)
			.query((row, number) -> new LoanImpact(equipmentCode, row.getString("name"), row.getLong("other_available"),
					row.getLong("lots_waiting")))
			.single();
	}

	/** 在這個時間點，設備正借給哪個部門而且還沒歸還；沒有借出時是空的。 */
	public Optional<String> findBorrower(Long equipmentId, Instant at) {
		return jdbc.sql("""
				SELECT d.name FROM equipment_loan l JOIN department d ON d.code = l.department_code
				WHERE l.equipment_id = :equipmentId AND l.started_at <= :at
				  AND (l.returned_at IS NULL OR l.returned_at > :at)
				ORDER BY l.started_at DESC
				LIMIT 1
				""")
			.param("equipmentId", equipmentId)
			.param("at", at.atOffset(ZoneOffset.UTC))
			.query(String.class)
			.optional();
	}

	private static String conditions(LoanQuery query, Map<String, Object> params) {
		StringBuilder where = new StringBuilder(" WHERE true");
		if (!CollectionUtils.isEmpty(query.status())) {
			where.append(" AND l.status IN (:status)");
			params.put("status", query.status().stream().map(LoanStatus::name).toList());
		}
		if (StringUtils.hasText(query.equipmentId())) {
			where.append(" AND e.equipment_code = :equipmentId");
			params.put("equipmentId", query.equipmentId().strip());
		}
		if (StringUtils.hasText(query.departmentCode())) {
			where.append(" AND l.department_code = :departmentCode");
			params.put("departmentCode", query.departmentCode().strip());
		}
		return where.toString();
	}

	private static LoanResponse toLoan(ResultSet row, Instant now) throws SQLException {
		LoanStatus status = LoanStatus.valueOf(row.getString("status"));
		Instant plannedEnd = instant(row, "planned_end");
		boolean overdue = (status == LoanStatus.IN_USE || status == LoanStatus.QUALIFYING) && now.isAfter(plannedEnd);
		return new LoanResponse(row.getLong("id"), row.getString("equipment_code"), row.getString("equipment_name"),
				row.getString("owner_name"), row.getString("borrower_name"),
				LoanPurpose.valueOf(row.getString("purpose")), row.getString("reason"), instant(row, "planned_start"),
				plannedEnd, status, overdue, instant(row, "started_at"), instant(row, "returned_at"));
	}

	private static Instant instant(ResultSet row, String column) throws SQLException {
		OffsetDateTime time = row.getObject(column, OffsetDateTime.class);
		return time == null ? null : time.toInstant();
	}

}
