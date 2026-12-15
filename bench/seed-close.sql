-- Events for the period-close benchmark, straight into usage_events (run by bench/run.sh through psql).
-- Variables: run (the customer ref prefix close-<run>-), per_customer, period_from, period_to.
-- Each customer gets :per_customer api_calls events spread evenly over its first period, with the same
-- payload hash the API would store (meterCode|quantity|epochMillis), so the rows look ingested.

insert into usage_events (customer_id, event_id, meter_code, quantity, occurred_at, received_at, payload_hash)
select c.id,
       'seed-' || g,
       'api_calls',
       q.quantity,
       t.occurred_at,
       now(),
       encode(sha256(convert_to('api_calls|' || q.quantity || '|'
           || (extract(epoch from t.occurred_at) * 1000)::bigint, 'UTF8')), 'hex')
from customers c
cross join generate_series(1, :per_customer) g
cross join lateral (select (g % 50) + 1 as quantity) q
cross join lateral (
    select date_trunc('milliseconds', :'period_from'::timestamptz
        + (:'period_to'::timestamptz - :'period_from'::timestamptz) * ((g - 0.5) / :per_customer)) as occurred_at
) t
where c.external_ref like 'close-' || :'run' || '-%';

analyze usage_events;
