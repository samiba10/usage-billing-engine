package io.github.samiba10.billing.invoicing.internal;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code grace}: how long after a period ends late events are still billed on its invoice (ADR-9).
 * {@code closeInterval}: how often the close job looks for due periods.
 */
@ConfigurationProperties("billing.invoicing")
record InvoicingProperties(@DefaultValue("PT24H") Duration grace, @DefaultValue("PT1M") Duration closeInterval) {}
