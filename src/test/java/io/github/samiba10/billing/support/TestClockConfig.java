package io.github.samiba10.billing.support;

import java.time.Instant;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Replaces the system clock with a {@link MutableClock} starting at {@link #START}. */
@TestConfiguration(proxyBeanMethods = false)
public class TestClockConfig {

  public static final Instant START = Instant.parse("2027-01-15T12:00:00Z");

  @Bean
  @Primary
  MutableClock mutableClock() {
    return new MutableClock(START);
  }
}
