package com.fabpulse.equipment.service;

import java.time.Instant;

import com.fabpulse.common.dto.PageQuery;
import com.fabpulse.common.dto.PageResponse;
import com.fabpulse.equipment.domain.Equipment;
import com.fabpulse.equipment.domain.EquipmentStatus;
import com.fabpulse.equipment.domain.EquipmentStatusHistory;
import com.fabpulse.equipment.dto.StatusHistoryResponse;
import com.fabpulse.equipment.repository.EquipmentStatusHistoryRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EquipmentStatusService {

	private final EquipmentService equipmentService;

	private final EquipmentStatusHistoryRepository historyRepository;

	public EquipmentStatusService(EquipmentService equipmentService,
			EquipmentStatusHistoryRepository historyRepository) {
		this.equipmentService = equipmentService;
		this.historyRepository = historyRepository;
	}

	/** 結束目前這一段狀態並開始下一段；呼叫端要先鎖住設備。 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void change(Equipment equipment, EquipmentStatus status, Long eventId, Instant changedAt) {
		Instant startedAt = historyRepository.findByEquipmentIdAndEndedAtIsNull(equipment.getId())
			.map(current -> endCurrent(current, changedAt))
			.orElse(changedAt);
		historyRepository.save(new EquipmentStatusHistory(equipment, equipment.getCurrentStatus(), status, eventId, startedAt));
		equipment.changeStatus(status);
	}

	@Transactional(readOnly = true)
	public PageResponse<StatusHistoryResponse> findHistory(String equipmentCode, PageQuery query) {
		Long equipmentId = equipmentService.require(equipmentCode).getId();
		return PageResponse.from(historyRepository.findByEquipmentId(equipmentId, query.newestFirst("startedAt")),
				StatusHistoryResponse::from);
	}

	/** 設備與伺服器的時鐘可能有落差，結束時間不能早於開始時間。 */
	private Instant endCurrent(EquipmentStatusHistory current, Instant changedAt) {
		Instant endedAt = changedAt.isBefore(current.getStartedAt()) ? current.getStartedAt() : changedAt;
		current.end(endedAt);
		// 每台設備只能有一筆未結束的紀錄，要先寫入結束時間才能新增下一筆
		historyRepository.flush();
		return endedAt;
	}

}
