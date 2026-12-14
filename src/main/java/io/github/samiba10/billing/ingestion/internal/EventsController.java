package io.github.samiba10.billing.ingestion.internal;

import io.github.samiba10.billing.ingestion.EventInput;
import io.github.samiba10.billing.ingestion.IngestResult;
import io.github.samiba10.billing.ingestion.IngestionPort;
import io.github.samiba10.billing.shared.DomainException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Seller-facing ingestion, authenticated by {@code X-Api-Key} ({@link ApiKeyFilter}). */
@RestController
@RequestMapping("/v1/events")
class EventsController {

  /** Missing fields fail the whole request (400); a blank event id is a per-event rejection. */
  record EventRequest(
      String eventId,
      @NotBlank String customerRef,
      @NotBlank String meterCode,
      @NotNull Long quantity,
      @NotNull Instant occurredAt) {

    EventInput toInput() {
      return new EventInput(eventId, customerRef, meterCode, quantity, occurredAt);
    }
  }

  record BatchRequest(@NotNull @Valid List<EventRequest> events) {}

  record BatchResponse(List<IngestResult> results) {}

  private final IngestionPort ingestion;

  EventsController(IngestionPort ingestion) {
    this.ingestion = ingestion;
  }

  @PostMapping
  BatchResponse batch(@Valid @RequestBody BatchRequest request) {
    int size = request.events().size();
    if (size < 1 || size > IngestionPort.MAX_BATCH) {
      throw new DomainException("batch_size", 400,
          "A batch holds 1.." + IngestionPort.MAX_BATCH + " events, this one has " + size);
    }
    return new BatchResponse(ingestion.ingest(request.events().stream().map(EventRequest::toInput).toList()));
  }

  /** 202 ACCEPTED or DUPLICATE, 409 CONFLICT, 422 REJECTED. */
  @PostMapping("/one")
  ResponseEntity<IngestResult> one(@Valid @RequestBody EventRequest request) {
    IngestResult result = ingestion.ingest(List.of(request.toInput())).get(0);
    int status = switch (result.status()) {
      case ACCEPTED, DUPLICATE -> 202;
      case CONFLICT -> 409;
      case REJECTED -> 422;
    };
    return ResponseEntity.status(status).body(result);
  }
}
