package com.fabpulse.material.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.fabpulse.common.dto.PageResponse;
import com.fabpulse.common.exception.ConflictException;
import com.fabpulse.common.exception.ResourceNotFoundException;
import com.fabpulse.lot.service.LotTracker;
import com.fabpulse.material.dto.BlockMaterialRequest;
import com.fabpulse.material.dto.MaterialQuery;
import com.fabpulse.material.dto.MaterialResponse;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/** 原料批號的查詢與停用；停用時一併扣留受影響的批次。 */
@Service
public class MaterialService {

	private static final String SELECT_MATERIAL = """
			SELECT m.*, u.lots, u.unfinished
			FROM material_lot m
			CROSS JOIN LATERAL (
			    SELECT count(*) AS lots, count(*) FILTER (WHERE l.status NOT IN ('COMPLETED', 'CLOSED')) AS unfinished
			    FROM lot l WHERE l.id IN (SELECT s.lot_id FROM lot_step s WHERE s.material_code = m.code)
			) u
			""";

	private final JdbcClient jdbc;

	private final LotTracker lotTracker;

	private final Clock clock;

	public MaterialService(JdbcClient jdbc, LotTracker lotTracker, Clock clock) {
		this.jdbc = jdbc;
		this.lotTracker = lotTracker;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public PageResponse<MaterialResponse> search(MaterialQuery query) {
		Map<String, Object> params = new HashMap<>();
		StringBuilder where = new StringBuilder(" WHERE true");
		if (query.blocked() != null) {
			where.append(" AND (m.blocked_at IS NOT NULL) = :blocked");
			params.put("blocked", query.blocked());
		}
		if (StringUtils.hasText(query.keyword())) {
			where.append(" AND position(upper(:keyword) IN upper(m.code)) > 0");
			params.put("keyword", query.keyword().strip());
		}
		long total = jdbc.sql("SELECT count(*) FROM material_lot m" + where).params(params).query(Long.class).single();
		List<MaterialResponse> items = jdbc
			.sql(SELECT_MATERIAL + where + " ORDER BY m.first_used_at DESC, m.code LIMIT :size OFFSET :offset")
			.params(params)
			.param("size", query.size())
			.param("offset", (long) query.page() * query.size())
			.query((row, number) -> toMaterial(row))
			.list();
		return new PageResponse<>(items, query.page(), query.size(), total, (int) Math.ceilDiv(total, query.size()));
	}

	@Transactional(readOnly = true)
	public MaterialResponse get(String code) {
		return jdbc.sql(SELECT_MATERIAL + " WHERE m.code = :code")
			.param("code", code)
			.query((row, number) -> toMaterial(row))
			.optional()
			.orElseThrow(() -> notFound(code));
	}

	/** 重工時換過原料的步驟只看最後一次；已經完成的批次不能扣留，由批次列表查詢。 */
	@Transactional
	public void block(String code, BlockMaterialRequest request) {
		boolean blocked = jdbc.sql("SELECT blocked_at IS NOT NULL FROM material_lot WHERE code = :code FOR UPDATE")
			.param("code", code)
			.query(Boolean.class)
			.optional()
			.orElseThrow(() -> notFound(code));
		if (blocked) {
			throw new ConflictException("這批原料已經停用了。");
		}
		Instant now = clock.instant();
		jdbc.sql("UPDATE material_lot SET blocked_at = :at, blocked_by = :by, block_reason = :reason WHERE code = :code")
			.param("at", now.atOffset(ZoneOffset.UTC))
			.param("by", request.blockedBy().strip())
			.param("reason", request.reason().strip())
			.param("code", code)
			.update();
		jdbc.sql("""
				SELECT DISTINCT l.lot_code FROM lot l JOIN lot_step s ON s.lot_id = l.id
				WHERE s.material_code = :code AND l.status IN ('WAITING', 'PROCESSING')
				  AND NOT EXISTS (SELECT 1 FROM lot_step r
				                  WHERE r.lot_id = s.lot_id AND r.step_no = s.step_no AND r.id > s.id)
				ORDER BY l.lot_code
				""")
			.param("code", code)
			.query(String.class)
			.list()
			.forEach(lotCode -> lotTracker.holdForMaterial(lotCode, code, now));
	}

	private static MaterialResponse toMaterial(ResultSet row) throws SQLException {
		return new MaterialResponse(row.getString("code"), instant(row, "first_used_at"), instant(row, "blocked_at"),
				row.getString("blocked_by"), row.getString("block_reason"), row.getLong("lots"),
				row.getLong("unfinished"));
	}

	private static Instant instant(ResultSet row, String column) throws SQLException {
		OffsetDateTime time = row.getObject(column, OffsetDateTime.class);
		return time == null ? null : time.toInstant();
	}

	private static ResourceNotFoundException notFound(String code) {
		return new ResourceNotFoundException("找不到原料批號 " + code);
	}

}
