package com.fabpulse.lot.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.fabpulse.lot.domain.Lot;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface LotRepository extends JpaRepository<Lot, Long> {

	/** 鎖住這個批次，讓事件處理、期限檢查與人員判定不會同時修改。 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select l from Lot l where l.lotCode = :lotCode")
	Optional<Lot> findForUpdate(String lotCode);

	boolean existsByLotCode(String lotCode);

	@Query("select count(l) from Lot l where l.releasedBy is not null and l.status in (WAITING, PROCESSING)")
	long countReleasedInProcess();

	@Query("""
			select l.lotCode from Lot l
			where (l.status = WAITING and l.queueDeadline < :overdueBefore)
			   or (l.status in (WAITING, PROCESSING) and l.lastProgressAt < :stalledBefore
			       and not exists (select s from LotStep s
			                       where s.lot = l and s.endedAt is null and s.dueAt >= :stalledBefore))
			order by l.id
			""")
	List<String> findCodesToCheck(Instant overdueBefore, Instant stalledBefore);

}
