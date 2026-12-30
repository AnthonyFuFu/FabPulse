package com.fabpulse.lot.service;

import java.time.Instant;
import java.time.ZoneOffset;

import com.fabpulse.common.exception.ConflictException;
import com.fabpulse.lot.domain.Lot;
import com.fabpulse.lot.domain.ProcessStep;
import com.fabpulse.lot.repository.ProcessStepRepository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 判斷批次能不能重工，並送回曝光。
 *
 * <p>
 * 曝光後的圖案還在光阻上，去除光阻就能重做；蝕刻、離子植入或沉積之後已經改變晶圓，不能重來。
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class ReworkRoute {

	private static final String LITHO = "LITHO";

	private final ProcessStepRepository processStepRepository;

	private final JdbcClient jdbc;

	ReworkRoute(ProcessStepRepository processStepRepository, JdbcClient jdbc) {
		this.processStepRepository = processStepRepository;
		this.jdbc = jdbc;
	}

	void sendBack(Lot lot, String operator, String note, Instant at) {
		ProcessStep step = lastStep(lot);
		if (!LITHO.equals(step.getEquipmentGroup())) {
			throw new ConflictException(
					"最後做的是第 %d 步（%s），只有曝光後、還沒進行下一步的批次可以重工。".formatted(step.getStepNo(), step.getName()));
		}
		if (usedBlockedMaterialBefore(lot, step)) {
			throw new ConflictException("之前的步驟用過停用的原料，重做這次曝光無法補救。");
		}
		jdbc.sql("UPDATE lot_step SET ended_at = :at WHERE lot_id = :lotId AND ended_at IS NULL")
			.param("at", at.atOffset(ZoneOffset.UTC))
			.param("lotId", lot.getId())
			.update();
		jdbc.sql("""
				INSERT INTO lot_rework (lot_id, step_no, hold_reason, held_at, operator, note, reworked_at)
				VALUES (:lotId, :stepNo, :holdReason, :heldAt, :operator, :note, :at)
				""")
			.param("lotId", lot.getId())
			.param("stepNo", step.getStepNo())
			.param("holdReason", lot.getHoldReason().name())
			.param("heldAt", lot.getHeldAt().atOffset(ZoneOffset.UTC))
			.param("operator", operator)
			.param("note", note)
			.param("at", at.atOffset(ZoneOffset.UTC))
			.update();
		lot.rework(step, at);
	}

	/** 被扣留的批次一定做過至少一步。 */
	private ProcessStep lastStep(Lot lot) {
		int stepNo = jdbc.sql("SELECT step_no FROM lot_step WHERE lot_id = :lotId ORDER BY started_at DESC, id DESC LIMIT 1")
			.param("lotId", lot.getId())
			.query(Integer.class)
			.single();
		return processStepRepository.findById(stepNo).orElseThrow();
	}

	/** 同一步重做過時，只看最後一次。 */
	private boolean usedBlockedMaterialBefore(Lot lot, ProcessStep step) {
		return jdbc.sql("""
				SELECT EXISTS (
				    SELECT 1 FROM lot_step s JOIN material_lot m ON m.code = s.material_code
				    WHERE s.lot_id = :lotId AND s.step_no < :stepNo AND m.blocked_at IS NOT NULL
				      AND NOT EXISTS (SELECT 1 FROM lot_step r
				                      WHERE r.lot_id = s.lot_id AND r.step_no = s.step_no AND r.id > s.id))
				""")
			.param("lotId", lot.getId())
			.param("stepNo", step.getStepNo())
			.query(Boolean.class)
			.single();
	}

}
