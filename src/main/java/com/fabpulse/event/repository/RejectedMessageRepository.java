package com.fabpulse.event.repository;

import com.fabpulse.event.domain.RejectedMessage;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RejectedMessageRepository extends JpaRepository<RejectedMessage, Long> {

}
