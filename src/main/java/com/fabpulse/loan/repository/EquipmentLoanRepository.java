package com.fabpulse.loan.repository;

import java.time.Instant;

import com.fabpulse.loan.domain.EquipmentLoan;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface EquipmentLoanRepository extends JpaRepository<EquipmentLoan, Long> {

	/** 核准或使用中的借用是否與這段時間重疊；逾期還沒歸還的，至少佔用到現在。 */
	@Query("""
			select count(l) > 0 from EquipmentLoan l
			where l.equipment.id = :equipmentId and l.plannedStart < :end
			  and ((l.status in (APPROVED, IN_USE, QUALIFYING) and l.plannedEnd > :start)
			    or (l.status in (IN_USE, QUALIFYING) and :now >= :start))
			""")
	boolean isBooked(Long equipmentId, Instant start, Instant end, Instant now);

}
