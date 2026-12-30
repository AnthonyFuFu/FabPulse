package com.fabpulse.lot.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.fabpulse.lot.domain.LotStep;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface LotStepRepository extends JpaRepository<LotStep, Long> {

	Optional<LotStep> findFirstByLotIdAndStepNoAndEndedAtIsNullOrderByIdDesc(Long lotId, int stepNo);

	boolean existsByLotIdAndEndedAtIsNullAndDueAtGreaterThanEqual(Long lotId, Instant time);

	/** 有批次超過標準時間還沒出站的設備；被扣留的批次已經另外提醒，不算在內。 */
	@Query("""
			select distinct s.equipment.id from LotStep s
			where s.endedAt is null and s.dueAt < :dueBefore and s.lot.status = PROCESSING
			""")
	List<Long> findEquipmentIdsOverdue(Instant dueBefore);

	@Query("""
			select s from LotStep s join fetch s.lot l
			where s.equipment.id = :equipmentId and s.endedAt is null and s.dueAt < :dueBefore and l.status = PROCESSING
			order by s.dueAt, s.id
			""")
	List<LotStep> findOverdue(Long equipmentId, Instant dueBefore);

}
