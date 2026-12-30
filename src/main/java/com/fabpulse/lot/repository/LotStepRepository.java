package com.fabpulse.lot.repository;

import java.util.Optional;

import com.fabpulse.lot.domain.LotStep;

import org.springframework.data.jpa.repository.JpaRepository;

public interface LotStepRepository extends JpaRepository<LotStep, Long> {

	Optional<LotStep> findFirstByLotIdAndStepNoAndEndedAtIsNullOrderByIdDesc(Long lotId, int stepNo);

}
