package com.fabpulse.support;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

/** 以真正的 PostgreSQL 與 Mosquitto 啟動整個應用程式；沒有 Docker 的電腦會略過。 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@EnabledIfDockerAvailable
@SpringBootTest
@AutoConfigureMockMvc
@Import(ContainersConfiguration.class)
public @interface IntegrationTest {

}
