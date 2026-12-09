package io.github.samiba10.billing;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

class ModularityTest {

  /** Fails if a module reaches into another module's internals or the module graph has a cycle. */
  @Test
  void modulesRespectTheirBoundaries() {
    ApplicationModules.of(BillingApplication.class).verify();
  }
}
