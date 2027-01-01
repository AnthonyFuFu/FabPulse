package com.fabpulse.loan.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import com.fabpulse.common.exception.ConflictException;
import com.fabpulse.common.exception.InvalidRequestException;
import com.fabpulse.common.exception.ResourceNotFoundException;
import com.fabpulse.equipment.domain.Equipment;
import com.fabpulse.equipment.domain.EquipmentStatus;
import com.fabpulse.equipment.repository.EquipmentRepository;
import com.fabpulse.equipment.service.EquipmentService;
import com.fabpulse.loan.domain.EquipmentLoan;
import com.fabpulse.loan.domain.LoanAction;
import com.fabpulse.loan.domain.LoanChanged;
import com.fabpulse.loan.dto.LoanActionRequest;
import com.fabpulse.loan.dto.LoanRequest;
import com.fabpulse.loan.repository.EquipmentLoanRepository;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 設備借用的申請與後續操作。
 *
 * <p>
 * 每次操作都先鎖住設備，讓核准、開始使用與批次回報依序處理，不會重複借出同一台設備。
 */
@Service
@Transactional
public class LoanService {

	private static final Duration MAX_LENGTH = Duration.ofDays(14);

	private final EquipmentLoanRepository loanRepository;

	private final EquipmentRepository equipmentRepository;

	private final EquipmentService equipmentService;

	private final JdbcClient jdbc;

	private final Clock clock;

	private final ApplicationEventPublisher events;

	public LoanService(EquipmentLoanRepository loanRepository, EquipmentRepository equipmentRepository,
			EquipmentService equipmentService, JdbcClient jdbc, Clock clock, ApplicationEventPublisher events) {
		this.loanRepository = loanRepository;
		this.equipmentRepository = equipmentRepository;
		this.equipmentService = equipmentService;
		this.jdbc = jdbc;
		this.clock = clock;
		this.events = events;
	}

	/** 建立申請，回傳借用編號。 */
	public long request(LoanRequest request, String operator) {
		Instant now = clock.instant();
		if (!request.plannedEnd().isAfter(request.plannedStart()) || !request.plannedEnd().isAfter(now)) {
			throw new InvalidRequestException("歸還時間要晚於開始時間，而且不能是過去的時間。");
		}
		if (Duration.between(request.plannedStart(), request.plannedEnd()).compareTo(MAX_LENGTH) > 0) {
			throw new InvalidRequestException("一次最多借用 14 天。");
		}
		Equipment equipment = lock(equipmentService.require(request.equipmentId()).getId());
		if (ownerOf(equipment).equals(request.departmentCode())) {
			throw new InvalidRequestException("這台設備由借用部門自己管理，不需要申請。");
		}
		requireDepartment(request.departmentCode());
		requireFree(equipment, request.plannedStart(), request.plannedEnd(), now);

		EquipmentLoan loan = loanRepository.saveAndFlush(new EquipmentLoan(equipment, request.departmentCode(),
				request.purpose(), request.reason().strip(), request.plannedStart(), request.plannedEnd()));
		writeLog(loan, "REQUEST", operator, null, now);
		return loan.getId();
	}

	public void act(long loanId, LoanActionRequest request, String operator) {
		Instant now = clock.instant();
		Long equipmentId = jdbc.sql("SELECT equipment_id FROM equipment_loan WHERE id = :id")
			.param("id", loanId)
			.query(Long.class)
			.optional()
			.orElseThrow(() -> new ResourceNotFoundException("找不到借用紀錄 " + loanId));
		// 先鎖設備再讀取借用，讀到的狀態才是最新的
		Equipment equipment = lock(equipmentId);
		EquipmentLoan loan = loanRepository.findById(loanId).orElseThrow();
		LoanAction action = request.action();
		if (!action.isAllowedFrom(loan.getStatus())) {
			throw new ConflictException("這筆借用的狀態已經改變，請重新整理後再試。");
		}
		boolean needsReason = action == LoanAction.REJECT || action == LoanAction.FAIL;
		if (needsReason && !StringUtils.hasText(request.note())) {
			throw new InvalidRequestException("請填寫原因。");
		}
		if (action == LoanAction.APPROVE) {
			requireFree(equipment, loan.getPlannedStart(), loan.getPlannedEnd(), now);
		}
		else if (action == LoanAction.START) {
			requireReadyToStart(loan, equipment, now);
		}
		loan.apply(action, now);
		loanRepository.flush();
		writeLog(loan, action.name(), operator, request.note(), now);
	}

	private void requireReadyToStart(EquipmentLoan loan, Equipment equipment, Instant now) {
		if (now.isBefore(loan.getPlannedStart())) {
			throw new ConflictException("還沒到預定的開始時間。");
		}
		boolean usable = equipment.getCurrentStatus() == EquipmentStatus.RUN
				|| equipment.getCurrentStatus() == EquipmentStatus.IDLE;
		// 停機的設備可以直接開始保養
		if (!usable && !loan.getPurpose().isMaintenance()) {
			throw new ConflictException("設備目前停機或失聯，恢復後才能開始使用。");
		}
		Optional<String> lot = jdbc.sql("""
				SELECT l.lot_code FROM lot_step s JOIN lot l ON l.id = s.lot_id
				WHERE s.equipment_id = :equipmentId AND s.ended_at IS NULL AND l.status = 'PROCESSING'
				LIMIT 1
				""").param("equipmentId", equipment.getId()).query(String.class).optional();
		if (lot.isPresent()) {
			throw new ConflictException("設備正在加工批次 " + lot.get() + "，完成後才能開始使用。");
		}
	}

	private void requireFree(Equipment equipment, Instant start, Instant end, Instant now) {
		if (loanRepository.isBooked(equipment.getId(), start, end, now)) {
			throw new ConflictException("這段時間設備已經借出，請換一個時段或設備。");
		}
	}

	private void requireDepartment(String code) {
		if (jdbc.sql("SELECT 1 FROM department WHERE code = :code").param("code", code).query().listOfRows().isEmpty()) {
			throw new InvalidRequestException("找不到部門 " + code);
		}
	}

	private String ownerOf(Equipment equipment) {
		return jdbc.sql("SELECT department_code FROM equipment_group WHERE code = split_part(:equipmentCode, '-', 1)")
			.param("equipmentCode", equipment.getEquipmentCode())
			.query(String.class)
			.single();
	}

	private Equipment lock(Long equipmentId) {
		return equipmentRepository.findForUpdate(equipmentId).orElseThrow();
	}

	private void writeLog(EquipmentLoan loan, String action, String operator, String note, Instant at) {
		jdbc.sql("""
				INSERT INTO equipment_loan_log (loan_id, action, operator, note, acted_at)
				VALUES (:loanId, :action, :operator, :note, :at)
				""")
			.param("loanId", loan.getId())
			.param("action", action)
			.param("operator", operator)
			.param("note", StringUtils.hasText(note) ? note.strip() : null)
			.param("at", at.atOffset(ZoneOffset.UTC))
			.update();
		events.publishEvent(LoanChanged.from(loan));
	}

}
