package com.linksnap.linksnap;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class LinksnapApplication {

	public static void main(String[] args) {
		SpringApplication.run(LinksnapApplication.class, args);
	}

}
