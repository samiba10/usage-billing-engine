package io.github.samiba10.billing.ingestion.internal;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code billing.ingestion.api-key}: the seller's key, sent as {@code X-Api-Key}.
 * {@code billing.ingestion.future-tolerance}: how far ahead of now an event may be (default 5 minutes).
 */
@ConfigurationProperties("billing.ingestion")
record IngestionProperties(String apiKey, @DefaultValue("PT5M") Duration futureTolerance) {}
