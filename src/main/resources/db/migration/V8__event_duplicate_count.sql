-- How many times each stored event was sent again with the same payload (a DUPLICATE). The event itself
-- stays as first stored; only this counter moves. A CONFLICT (same id, different payload) is not counted.

alter table usage_events add column duplicate_count integer not null default 0 check (duplicate_count >= 0);

-- serves: the event explorer, a customer's events newest first (GET /v1/explorer/events)
create index usage_events_customer_occurred on usage_events (customer_id, occurred_at desc, id desc);
