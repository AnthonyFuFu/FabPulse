package com.fabpulse.lot.service;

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
import com.fabpulse.lot.domain.Disposition;
import com.fabpulse.lot.domain.HoldReason;
import com.fabpulse.lot.domain.Lot;
import com.fabpulse.lot.domain.LotChanged;
import com.fabpulse.lot.domain.LotStatus;
import com.fabpulse.lot.dto.DisposeLotRequest;
import com.fabpulse.lot.dto.LotQuery;
import com.fabpulse.lot.dto.LotResponse;
import com.fabpulse.lot.dto.LotStepResponse;
import com.fabpulse.lot.dto.ReleaseLotRequest;
import com.fabpulse.lot.dto.ReworkResponse;
import com.fabpulse.lot.repository.LotRepository;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

/** 批次的查詢、投片與扣留後的判定。 */
@Service
public class LotService {

	private static final String SELECT_LOT = """
			SELECT l.*, p.name AS step_name, (SELECT count(*) FROM process_step) AS total_steps,
			       (SELECT count(*) FROM lot_rework r WHERE r.lot_id = l.id) AS rework_count,
			       running.equipment_code, running.due_at,
			       CASE WHEN l.status = 'PROCESSING' THEN p.standard_minutes END AS standard_minutes
			FROM lot l JOIN process_step p ON p.step_no = l.current_step_no
			LEFT JOIN LATERAL (
			    SELECT e.equipment_code, s.due_at FROM lot_step s JOIN equipment e ON e.id = s.equipment_id
			    WHERE s.lot_id = l.id AND s.step_no = l.current_step_no AND s.ended_at IS NULL
			    ORDER BY s.id DESC LIMIT 1
			) running ON l.status = 'PROCESSING'
			""";

	/** 先列出需要處理的：扣留中、等待期限最近的、最快要出站的，最後是已結束的。 */
	private static final String ORDER = """
			 ORDER BY CASE l.status WHEN 'HOLD' THEN 0 WHEN 'WAITING' THEN 1 WHEN 'PROCESSING' THEN 2 ELSE 3 END,
			          CASE WHEN l.status = 'WAITING' THEN l.queue_deadline ELSE running.due_at END NULLS LAST, l.last_progress_at DESC, l.id DESC
			 LIMIT :size OFFSET :offset
			""";

	private final LotRepository lotRepository;

	private final ReworkRoute reworkRoute;

	private final LotProperties properties;

	private final JdbcClient jdbc;

	private final Clock clock;

	private final ApplicationEventPublisher events;

	public LotService(LotRepository lotRepository, ReworkRoute reworkRoute, LotProperties properties, JdbcClient jdbc,
			Clock clock, ApplicationEventPublisher events) {
		this.lotRepository = lotRepository;
		this.reworkRoute = reworkRoute;
		this.properties = properties;
		this.jdbc = jdbc;
		this.clock = clock;
		this.events = events;
	}

	@Transactional(readOnly = true)
	public PageResponse<LotResponse> search(LotQuery query) {
		Map<String, Object> params = new HashMap<>();
		String where = conditions(query, params);
		long total = jdbc.sql("SELECT count(*) FROM lot l" + where).params(params).query(Long.class).single();
		List<LotResponse> items = jdbc.sql(SELECT_LOT + where + ORDER)
			.params(params)
			.param("size", query.size())
			.param("offset", (long) query.page() * query.size())
			.query((row, number) -> toLot(row))
			.list();
		return new PageResponse<>(items, query.page(), query.size(), total, (int) Math.ceilDiv(total, query.size()));
	}

	@Transactional(readOnly = true)
	public LotResponse get(String lotCode) {
		return jdbc.sql(SELECT_LOT + " WHERE l.lot_code = :lotCode")
			.param("lotCode", lotCode)
			.query((row, number) -> toLot(row))
			.optional()
			.orElseThrow(() -> notFound(lotCode));
	}

	/** 完整的流程，依步驟排列，並附上實際使用的設備、配方與等待時間。 */
	@Transactional(readOnly = true)
	public List<LotStepResponse> steps(String lotCode) {
		get(lotCode);
		return jdbc.sql("""
				SELECT p.*, e.equipment_code, s.recipe AS used_recipe, s.material_code, s.started_at, s.ended_at,
				       s.due_at, s.waited_seconds
				FROM process_step p
				LEFT JOIN (
				    SELECT s.*, extract(epoch FROM s.started_at - lag(s.ended_at) OVER (ORDER BY s.started_at, s.id))::bigint
				                AS waited_seconds
				    FROM lot_step s JOIN lot l ON l.id = s.lot_id
				    WHERE l.lot_code = :lotCode
				) s ON s.step_no = p.step_no
				LEFT JOIN equipment e ON e.id = s.equipment_id
				ORDER BY p.step_no, s.started_at, s.id
				""")
			.param("lotCode", lotCode)
			.query((row, number) -> new LotStepResponse(row.getInt("step_no"), row.getString("name"),
					row.getString("recipe"), row.getObject("max_queue_minutes", Integer.class),
					row.getInt("standard_minutes"),
					row.getString("equipment_code"), row.getString("used_recipe"),
					row.getString("material_code"), instant(row, "started_at"), instant(row, "ended_at"),
					instant(row, "due_at"), row.getObject("waited_seconds", Long.class)))
			.list();
	}

	@Transactional(readOnly = true)
	public List<ReworkResponse> reworks(String lotCode) {
		get(lotCode);
		return jdbc.sql("""
				SELECT r.*, p.name FROM lot_rework r
				JOIN lot l ON l.id = r.lot_id JOIN process_step p ON p.step_no = r.step_no
				WHERE l.lot_code = :lotCode ORDER BY r.id
				""")
			.param("lotCode", lotCode)
			.query((row, number) -> new ReworkResponse(row.getInt("step_no"), row.getString("name"),
					HoldReason.valueOf(row.getString("hold_reason")), row.getString("operator"), row.getString("note"),
					instant(row, "reworked_at")))
			.list();
	}

	@Transactional
	public void release(ReleaseLotRequest request) {
		if (lotRepository.existsByLotCode(request.lotId())) {
			throw new ConflictException("已經有叫做 " + request.lotId() + " 的批次，請換一個名稱。");
		}
		if (lotRepository.countReleasedInProcess() >= properties.maxReleased()) {
			throw new ConflictException("最多同時投 %d 批，請等前面的完成。".formatted(properties.maxReleased()));
		}
		Lot lot = lotRepository.save(Lot.release(request.lotId(), request.releasedBy().strip(), clock.instant()));
		events.publishEvent(LotChanged.from(lot));
	}

	@Transactional
	public void dispose(String lotCode, DisposeLotRequest request) {
		Lot lot = lotRepository.findForUpdate(lotCode).orElseThrow(() -> notFound(lotCode));
		if (lot.getStatus() != LotStatus.HOLD) {
			throw new ConflictException(
					lot.getStatus() == LotStatus.CLOSED ? "這個批次已經判定過了。" : "這個批次沒有被扣留，不需要判定。");
		}
		String operator = request.disposedBy().strip();
		String note = request.note().strip();
		if (request.disposition() == Disposition.REWORK) {
			reworkRoute.sendBack(lot, operator, note, clock.instant());
		}
		else {
			lot.dispose(request.disposition(), operator, note, clock.instant());
		}
		events.publishEvent(LotChanged.from(lot));
	}

	/** 只組合固定的條件，使用者輸入的內容都用參數傳入。 */
	private static String conditions(LotQuery query, Map<String, Object> params) {
		StringBuilder where = new StringBuilder(" WHERE true");
		if (!CollectionUtils.isEmpty(query.status())) {
			where.append(" AND l.status IN (:status)");
			params.put("status", query.status().stream().map(LotStatus::name).toList());
		}
		if (StringUtils.hasText(query.keyword())) {
			where.append(" AND position(upper(:keyword) IN upper(l.lot_code)) > 0");
			params.put("keyword", query.keyword().strip());
		}
		if (StringUtils.hasText(query.materialLotId())) {
			where.append(" AND EXISTS (SELECT 1 FROM lot_step m WHERE m.lot_id = l.id AND m.material_code = :materialLotId)");
			params.put("materialLotId", query.materialLotId().strip());
		}
		if (query.released() != null) {
			where.append(" AND (l.released_by IS NOT NULL) = :released");
			params.put("released", query.released());
		}
		boolean byEquipment = StringUtils.hasText(query.equipmentId());
		if (byEquipment) {
			where.append("""
					 AND EXISTS (SELECT 1 FROM lot_step s JOIN equipment e ON e.id = s.equipment_id
					             WHERE s.lot_id = l.id AND e.equipment_code = :equipmentId
					""");
			params.put("equipmentId", query.equipmentId().strip());
		}
		if (query.from() != null) {
			where.append(byEquipment ? " AND (s.ended_at IS NULL OR s.ended_at >= :from)" : " AND l.started_at >= :from");
			params.put("from", query.from().atOffset(ZoneOffset.UTC));
		}
		if (query.to() != null) {
			where.append(byEquipment ? " AND s.started_at < :to" : " AND l.started_at < :to");
			params.put("to", query.to().atOffset(ZoneOffset.UTC));
		}
		return where.append(byEquipment ? ")" : "").toString();
	}

	private static LotResponse toLot(ResultSet row) throws SQLException {
		return new LotResponse(row.getString("lot_code"), row.getInt("wafer_count"),
				LotStatus.valueOf(row.getString("status")), row.getInt("current_step_no"), row.getString("step_name"),
				row.getInt("total_steps"), instant(row, "queue_deadline"),
				optional(HoldReason.class, row.getString("hold_reason")), row.getString("hold_message"),
				instant(row, "held_at"), optional(Disposition.class, row.getString("disposition")),
				row.getString("disposed_by"), instant(row, "disposed_at"), row.getString("disposition_note"),
				instant(row, "started_at"), instant(row, "last_progress_at"), instant(row, "completed_at"),
				row.getInt("rework_count"), row.getString("released_by"), row.getString("equipment_code"),
				instant(row, "due_at"), row.getObject("standard_minutes", Integer.class));
	}

	private static <E extends Enum<E>> E optional(Class<E> type, String name) {
		return name == null ? null : Enum.valueOf(type, name);
	}

	private static Instant instant(ResultSet row, String column) throws SQLException {
		OffsetDateTime time = row.getObject(column, OffsetDateTime.class);
		return time == null ? null : time.toInstant();
	}

	private static ResourceNotFoundException notFound(String lotCode) {
		return new ResourceNotFoundException("找不到批次 " + lotCode);
	}

}
