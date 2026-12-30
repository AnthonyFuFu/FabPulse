package com.fabpulse.event.service;

import com.fabpulse.common.dto.PageQuery;
import com.fabpulse.common.dto.PageResponse;
import com.fabpulse.equipment.service.EquipmentService;
import com.fabpulse.event.dto.EventQuery;
import com.fabpulse.event.dto.EventResponse;
import com.fabpulse.event.repository.EquipmentEventRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class EventQueryService {

	private final EquipmentService equipmentService;

	private final EquipmentEventRepository eventRepository;

	public EventQueryService(EquipmentService equipmentService, EquipmentEventRepository eventRepository) {
		this.equipmentService = equipmentService;
		this.eventRepository = eventRepository;
	}

	public PageResponse<EventResponse> findByEquipment(String equipmentCode, EventQuery query) {
		Long equipmentId = equipmentService.require(equipmentCode).getId();
		var page = new PageQuery(query.page(), query.size()).newestFirst("occurredAt");
		return PageResponse.from(eventRepository.findByEquipmentIdAndEventTypeIn(equipmentId, query.eventType(), page),
				EventResponse::from);
	}

}
