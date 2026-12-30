package com.fabpulse.material.service;

import java.time.Instant;
import java.time.ZoneOffset;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 登記設備使用的原料批號。 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class MaterialRegistry {

	private final JdbcClient jdbc;

	MaterialRegistry(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * 第一次看到的批號會自動登記。鎖到交易結束，停用原料時才不會漏掉正在寫入的批次。
	 * @return 這批原料是否已經停用
	 */
	public boolean use(String code, Instant at) {
		if (code == null) {
			return false;
		}
		jdbc.sql("INSERT INTO material_lot (code, first_used_at) VALUES (:code, :at) ON CONFLICT DO NOTHING")
			.param("code", code)
			.param("at", at.atOffset(ZoneOffset.UTC))
			.update();
		return jdbc.sql("SELECT blocked_at IS NOT NULL FROM material_lot WHERE code = :code FOR SHARE")
			.param("code", code)
			.query(Boolean.class)
			.single();
	}

}
