package com.fabpulse;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@ConfigurationPropertiesScan
@SpringBootApplication
public class FabPulseApplication {

	public static void main(String[] args) {
		SpringApplication.run(FabPulseApplication.class, args);
	}

}
