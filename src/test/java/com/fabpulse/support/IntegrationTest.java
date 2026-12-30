package com.fabpulse.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

/** 以真正的 PostgreSQL 與 Mosquitto 啟動整個應用程式；沒有 Docker 的電腦會略過。 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@EnabledIfDockerAvailable
// 失聯檢查由測試自己呼叫，不讓排程在測試中途改變狀態；標準時間的 1 小時固定是 1 分鐘，不受展示速度影響
@SpringBootTest(properties = { "fabpulse.alarm.offline-check-interval=1h", "fabpulse.lot.hour-length=1m" })
@AutoConfigureMockMvc
@AutoConfigureMetrics
@Import(ContainersConfiguration.class)
public @interface IntegrationTest {

}
