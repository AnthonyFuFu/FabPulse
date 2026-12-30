package com.fabpulse.lot.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import com.fabpulse.equipment.domain.Equipment;
import com.fabpulse.loan.service.LoanQueryService;
import com.fabpulse.lot.domain.HoldReason;
import com.fabpulse.lot.domain.Lot;
import com.fabpulse.lot.domain.LotChanged;
import com.fabpulse.lot.domain.LotStatus;
import com.fabpulse.lot.domain.LotStep;
import com.fabpulse.lot.domain.ProcessStep;
import com.fabpulse.lot.dto.LotReport;
import com.fabpulse.lot.repository.LotRepository;
import com.fabpulse.lot.repository.LotStepRepository;
import com.fabpulse.lot.repository.ProcessStepRepository;
import com.fabpulse.material.service.MaterialRegistry;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 依設備回報更新批次的進度，並與製程流程比對；不符合時扣留批次。
 *
 * <p>
 * 本系統不控制設備，所以只能發現並記錄問題，不能阻止設備加工。
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class LotTracker {

	private static final Logger log = LoggerFactory.getLogger(LotTracker.class);

	private final LotRepository lotRepository;

	private final LotStepRepository lotStepRepository;

	private final ProcessStepRepository processStepRepository;

	private final LoanQueryService loanQueryService;

	private final MaterialRegistry materialRegistry;

	private final LotProperties properties;

	private final ApplicationEventPublisher events;

	LotTracker(LotRepository lotRepository, LotStepRepository lotStepRepository,
			ProcessStepRepository processStepRepository, LoanQueryService loanQueryService,
			MaterialRegistry materialRegistry, LotProperties properties, ApplicationEventPublisher events) {
		this.lotRepository = lotRepository;
		this.lotStepRepository = lotStepRepository;
		this.processStepRepository = processStepRepository;
		this.loanQueryService = loanQueryService;
		this.materialRegistry = materialRegistry;
		this.properties = properties;
		this.events = events;
	}

	public boolean isKnownStep(int stepNo) {
		return processStepRepository.existsById(stepNo);
	}

	/** 第一次看到的批次從回報的步驟開始追蹤。 */
	public void onStarted(Equipment equipment, LotReport report, Instant at) {
		ProcessStep step = processStepRepository.findById(report.stepNo()).orElseThrow();
		// 先鎖原料再鎖批次，順序與停用原料相同，才不會互相等待
		boolean materialBlocked = materialRegistry.use(report.materialLotId(), at);
		Lot lot = lotRepository.findForUpdate(report.lotId())
			.orElseGet(() -> lotRepository.save(new Lot(report.lotId(), report.stepNo(), at)));
		lotStepRepository.save(new LotStep(lot, report.stepNo(), equipment, report.recipe(),
				report.materialLotId(), at, step.dueAfter(at, properties.hourLength())));
		if (!lot.isInProcess()) {
			log.warn("Lot {} is {} but {} started step {}", lot.getLotCode(), lot.getStatus(),
					equipment.getEquipmentCode(), report.stepNo());
			return;
		}

		Optional<String> mismatch = findMismatch(lot, step, equipment, report)
			.or(() -> loanQueryService.findBorrower(equipment.getId(), at)
				.map(borrower -> "%s 借給%s，還沒通過驗證歸還，不能加工生產批次".formatted(equipment.getEquipmentCode(), borrower)));
		Instant deadline = lot.getQueueDeadline();
		lot.startStep(report.stepNo(), at);
		if (mismatch.isPresent()) {
			lot.hold(HoldReason.MISPROCESS, mismatch.get(), at);
		}
		else if (materialBlocked) {
			lot.hold(HoldReason.MATERIAL_BLOCKED, blockedMessage(report.materialLotId()), at);
		}
		else if (deadline != null && at.isAfter(deadline)) {
			lot.hold(HoldReason.QUEUE_TIME_EXCEEDED, overdueMessage(step), at);
		}
		events.publishEvent(LotChanged.from(lot));
	}

	public void onCompleted(LotReport report, Instant at) {
		Optional<Lot> found = lotRepository.findForUpdate(report.lotId());
		if (found.isEmpty()) {
			log.warn("Completed step {} of unknown lot {}", report.stepNo(), report.lotId());
			return;
		}
		Lot lot = found.get();
		lotStepRepository.findFirstByLotIdAndStepNoAndEndedAtIsNullOrderByIdDesc(lot.getId(), report.stepNo())
			.ifPresent(step -> step.end(at));
		if (lot.getStatus() != LotStatus.PROCESSING || lot.getCurrentStepNo() != report.stepNo()) {
			return;
		}
		processStepRepository.findById(report.stepNo() + 1)
			.ifPresentOrElse(next -> lot.waitFor(next, at), () -> lot.complete(at));
		events.publishEvent(LotChanged.from(lot));
	}

	/** 不等設備開始下一步，期限一過就扣留；下一步可能永遠不會開始。 */
	public void holdIfOverdue(String lotCode, Instant now) {
		Lot lot = lotRepository.findForUpdate(lotCode).orElseThrow();
		if (!lot.isInProcess()) {
			return;
		}
		// 取得鎖之前可能剛好有進度，再確認一次
		if (lot.getQueueDeadline() != null && lot.getQueueDeadline().isBefore(now.minus(properties.grace()))) {
			ProcessStep step = processStepRepository.findById(lot.getCurrentStepNo()).orElseThrow();
			lot.hold(HoldReason.QUEUE_TIME_EXCEEDED, overdueMessage(step), now);
		}
		else if (isStalled(lot, now.minus(properties.stalledAfter()))) {
			lot.hold(HoldReason.STALLED, "第 %d 步超過 %d 分鐘沒有進度，請確認晶圓實際的位置".formatted(lot.getCurrentStepNo(),
					properties.stalledAfter().toMinutes()), now);
		}
		else {
			return;
		}
		events.publishEvent(LotChanged.from(lot));
	}

	/** 加工中的批次從應該完成的時間起算，標準時間很長的步驟才不會被誤判。 */
	private boolean isStalled(Lot lot, Instant stalledBefore) {
		return lot.getLastProgressAt().isBefore(stalledBefore)
				&& !lotStepRepository.existsByLotIdAndEndedAtIsNullAndDueAtGreaterThanEqual(lot.getId(), stalledBefore);
	}

	/** 原料停用時，扣留用過它而且還在產線上的批次。 */
	public void holdForMaterial(String lotCode, String materialLotId, Instant now) {
		Lot lot = lotRepository.findForUpdate(lotCode).orElseThrow();
		if (lot.isInProcess()) {
			lot.hold(HoldReason.MATERIAL_BLOCKED, blockedMessage(materialLotId), now);
			events.publishEvent(LotChanged.from(lot));
		}
	}

	private static Optional<String> findMismatch(Lot lot, ProcessStep step, Equipment equipment, LotReport report) {
		int stepNo = report.stepNo();
		if (lot.getStatus() == LotStatus.PROCESSING) {
			return Optional.of("第 %d 步還沒有完成的紀錄，就開始第 %d 步".formatted(lot.getCurrentStepNo(), stepNo));
		}
		if (stepNo != lot.getCurrentStepNo()) {
			return Optional.of("應該做第 %d 步，實際做了第 %d 步".formatted(lot.getCurrentStepNo(), stepNo));
		}
		if (!step.accepts(equipment)) {
			return Optional.of("第 %d 步應該使用 %s 設備，實際使用 %s".formatted(stepNo, step.getEquipmentGroup(),
					equipment.getEquipmentCode()));
		}
		if (!step.getRecipe().equals(report.recipe())) {
			return Optional.of("第 %d 步的配方應該是 %s，實際使用 %s".formatted(stepNo, step.getRecipe(), report.recipe()));
		}
		return Optional.empty();
	}

	private static String blockedMessage(String materialLotId) {
		return "用了停用的原料 " + materialLotId;
	}

	private static String overdueMessage(ProcessStep step) {
		Duration limit = Duration.between(Instant.EPOCH, step.deadlineAfter(Instant.EPOCH));
		return "超過 %d 分鐘還沒開始第 %d 步（%s）".formatted(limit.toMinutes(), step.getStepNo(), step.getName());
	}

}
