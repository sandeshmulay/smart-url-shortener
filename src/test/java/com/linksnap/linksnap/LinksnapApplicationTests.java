package com.linksnap.linksnap;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class LinksnapApplicationTests {

	@Autowired
	private Environment environment;

	@Test
	void contextLoads() {
	}

	@Test
	void devDatabaseFromEnvFileIsNeverUsedByTests() {
		// The test-only guard in src/test/resources/config/application.properties must win
		// over the .env values, so a test without the container cannot reach the dev database.
		assertThat(environment.getProperty("spring.datasource.url"))
				.contains("tests-must-use-testcontainers");
	}

}
