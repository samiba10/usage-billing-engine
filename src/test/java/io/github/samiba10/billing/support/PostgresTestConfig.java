package io.github.samiba10.billing.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Real PostgreSQL 16 for every integration test (never H2). Import it with {@code @Import(PostgresTestConfig.class)}. */
@TestConfiguration(proxyBeanMethods = false)
public class PostgresTestConfig {

  @Bean
  @ServiceConnection
  PostgreSQLContainer postgres() {
    return new PostgreSQLContainer("postgres:16-alpine");
  }
}
