# Dashboard

A React app for a billing-ops person: customers, invoices, plans, reconciliation and events. It lives in
`frontend/` and is served by the Spring Boot app itself (ADR-12): one deployable, one origin, no CORS.

Task 11 built the foundation (login, layout, hosting, routes), Task 13 the customer screens, Task 14 the
invoice and reconciliation screens, Task 15 the plan screens and the price editor, Task 16 the event
explorer. Any other path shows "Page not found".

## Run it

```bash
make up    # PostgreSQL + app (with the built dashboard) -> http://localhost:8080
make ui    # dev server with hot reload -> http://localhost:5173, API calls proxied to :8080
```

Sign in with a dev user: `admin` / `admin-dev-password` or `viewer` / `viewer-dev-password`.

Frontend checks (CI job `frontend` runs the same):

```bash
cd frontend
npm ci
npm run typecheck
npm test
npm run build
```

Stack: React 18, TypeScript (`strict`), Vite, Tailwind CSS, React Router, Vitest + Testing Library.

## Sign-in

The dashboard uses the same HTTP Basic users as the API, with no new login system:

1. The login form calls `GET /v1/me` with the typed credentials. 200 returns `{"username", "role"}`, and
   the dashboard keeps the credentials and the user in `sessionStorage`. A refresh keeps you signed in;
   closing the tab signs you out.
2. Every call from the dashboard sends `X-Requested-With: XMLHttpRequest`. For such calls the server answers
   a bad login with a plain `401` and **no** `WWW-Authenticate` header, so the browser never opens its own
   login box. The form shows "Wrong username or password" instead. Calls without the header (curl, Swagger
   UI) still get the standard `WWW-Authenticate: Basic` challenge.
3. Roles: `ADMIN` sees every control. `VIEWER` reads only, and admin-only controls are hidden
   (`<AdminOnly>`). Hiding is for convenience: the API still refuses a viewer's write with `403`.

`fetchJson` (`src/api/client.ts`) is the only way the dashboard calls the API. It turns an error body
`{"code", "message"}` into `ApiError{status, code, message}`. A response that is not JSON (a proxy's HTML
error page, for example) becomes code `unknown`.

## Routes

| Route | Screen | Built in |
|---|---|---|
| `/login` | sign in; afterwards back to the page that was asked for | Task 11 |
| `/customers`, `/customers/:id` | customers, a customer's subscription, periods, usage, upcoming invoice | Task 13 |
| `/invoices`, `/invoices/:number` | invoices and adjustments | Task 14 |
| `/reconciliation` | the latest reconciliation run | Task 14 |
| `/plans`, `/plans/:code` | plans, versions and the price editor | Task 15 |
| `/events` | event explorer (duplicate, late and unbilled flags) | Task 16 |

Every route except `/login` needs a signed-in user. A signed-out visit to `/invoices/INV-000003` goes to
`/login` and comes back to the invoice after sign-in.

## Screens

### Customers (`/customers`)

One row per customer: external ref (links to the customer), name and id. The filter box narrows the list by
ref or name, case-insensitive, in the browser.

### Customer (`/customers/:id`)

| Section | Source | Shows |
|---|---|---|
| Subscriptions | `GET /v1/customers/{id}` | each subscription (start, anchor day, cancellation) and its segments: plan version as `pro v2`, from, to or `open` |
| Current period | `GET /v1/customers/{id}/periods`, `GET /v1/customers/{id}/usage?from=&to=` | usage per meter (SUM or MAX) over the open period, and the event count |
| Upcoming invoice | `GET /v1/customers/{id}/invoices/upcoming` | each line with quantity, amount and how it was rated (`0-999 x 1000 @ 0µ; ...`), and the total; "No open billing period" when the API says `no_open_period` |
| Billing periods | `GET /v1/customers/{id}/periods` | every period, newest first, with its state |

Plan version labels come from `GET /v1/plans` and each plan's versions. Until they load, a segment shows
`version 31`. Every time is shown in UTC, like billing.

### Invoices (`/invoices`)

The newest 200 documents of all customers (`GET /v1/invoices?limit=200`), newest number first: number,
type (`INVOICE` / `ADJUSTMENT`), customer, period, finalized time and total (a credit shows as `-$0.60`).
A type filter narrows the list. Admins also get two buttons that run the background jobs now:

- **Close due periods** (`POST /v1/periods/close-due`) shows "Closed 2 periods in 37 ms".
- **Re-rate due periods** (`POST /v1/periods/rerate-due`) shows "Issued 1 adjustment in 44 ms".

Both reload the list.

### Invoice (`/invoices/:number`)

The document's lines (quantity, amount, how it was rated) and total, then **every document of the same
period** (`GET /v1/periods/{id}/documents`). Adjustments are signed (`+$0.50`, `-$0.60`) and the footer
gives the period total: what the period costs today. An adjustment links to the invoice it adjusts.

Admins get **Re-rate period** (`POST /v1/periods/{id}/rerate`):

- `201` opens the new adjustment.
- `204` says "Nothing changed - no document issued", and no number is taken.

### Reconciliation (`/reconciliation`)

Rows of the latest run (`GET /v1/reconciliation`), problems first. Each row shows period, customer, meter,
usage, billed and a signed diff, with an `OK` / `MISMATCH` / `UNBILLED` badge. A status filter narrows the
rows, and the summary above them ("0 mismatches · 1 unbilled · 1 ok") always counts the whole run. Admins
get **Run now** (`POST /v1/reconciliation/run`), which shows the new run's rows.

### Plans (`/plans`, `/plans/:code`)

The list (`GET /v1/plans`) shows each plan's code, name and number of versions (corrections included).

A plan's page (`GET /v1/plans/{code}/versions`, `GET /v1/meters`) lists its versions newest first. Each
version shows:

- its effective date (UTC) and a `LOCKED` badge once a subscription uses it;
- the correction chain both ways: "corrected by v3" (a link to that version) and "corrects v1";
- its prices in dollars: a flat fee "$49.00 per period, prorated by the second", a per-unit or package
  price with its meter and unit, and tiered / volume prices as a table of `[from, to)` ranges, unit price
  and tier fee;
- the segments billed on it (`GET /v1/segments?planVersionId=`, each with its customer) linking to the
  customer pages, with a count of open ones, or "Not used by any subscription."

Admins get two ways to change prices, both through the price editor:

| Action | Shown on | Starts from | Sends |
|---|---|---|---|
| **New version** | the page header | the latest version by date (a correction wins over what it corrects) | `POST /v1/plans/{code}/versions` with an effective date (a day, `T00:00:00Z`) |
| **Correct prices** | a locked version not yet corrected | that version's prices | `POST /v1/plans/{code}/versions/{n}/corrections` (keeps the date, ADR-4) |

After either, the page reloads and says what happened ("Created v4, effective 2027-04-01 00:00 UTC", or
"v4 corrects v3. Run a re-rate to adjust invoiced periods."). The buttons come back only once the new list has loaded, so the next
editor never starts from stale prices.

### The price editor

One block per price: type (flat, per unit, tiered, volume, package), meter, amount in dollars, package
size, and for tiered / volume prices a row per tier (from, to, unit price, tier fee). "Add tier" starts the
next tier where the last one ends; the last tier's "to" stays empty (unbounded).

The editor checks what the server checks (`PlanValidator`) as soon as something changes, and keeps
**Create version** disabled until the list of problems is empty:

- the effective date is set (new versions);
- amounts parse as dollars with at most 6 decimals, quantities as whole numbers;
- tier 1 starts at 0, each tier starts where the previous one ends ("tier 2 starts at 1,500 but tier 1
  ends at 1,000"), ends after it starts, and only the last is unbounded;
- a package size is more than 0, at most one flat fee, at most one price per meter.

What the server still refuses (an unknown meter, say) shows as its `invalid_plan` message under the form.
The body holds only the fields a type uses, in integer micro-dollars: a tiered price is
`{"type":"TIERED","meterCode":"api_calls","tiers":[{"fromQty":0,"toQty":1000,"unitPriceMicros":0}, ...]}`,
and a tier fee of 0 is left out.

### Events (`/events`)

The event explorer (`GET /v1/explorer/events`) answers "what happened to this event?". Choose a customer,
optionally type the start of an event id, and **Search**. The query lives in the URL
(`/events?customerId=7&eventId=a-`), so a search can be linked; the customer page links to its own as
**Raw events**.

Each row is one stored event, newest first (up to 100): id, meter, quantity, occurred and received (UTC),
the billing period it falls in (or `none`), and flags:

| Flag | Means |
|---|---|
| **Duplicate x2** | sent again twice with the same payload; stored and billed once |
| **Late** | arrived after its period was invoiced; a re-rate bills it as an adjustment |
| **Unbilled: no subscription** | no subscription segment at `occurredAt` (before the start, after a cancellation) |
| **Unbilled: meter not priced** | the plan in force has no price for this meter |

A summary above the table counts them: "4 events · 1 late · 2 unbilled · 2 repeats counted".

A `403` from any admin action reads "Admins only" instead of breaking the page. The API enforces roles
even when the dashboard's role is stale.

## Money in the UI

Amounts arrive as integer cents and prices as integer micro-dollars. `src/lib/money.ts` formats them with
integer arithmetic and string padding only, with no floating-point division:

| Function | Examples |
|---|---|
| `formatCents(cents)` | `-60` -> `-$0.60`, `5` -> `$0.05`, `123456789` -> `$1,234,567.89` |
| `formatMicros(micros)` | `400` -> `$0.0004`, `1000` -> `$0.001`, `49000000` -> `$49.00` (2 to 6 decimals, as needed) |
| `formatSignedCents(cents)` | `50` -> `+$0.50`, `-60` -> `-$0.60` (adjustments next to their invoice) |
| `sumCents(amounts)` | exact sum; throws instead of losing precision (the period total) |
| `parseDollarsToMicros(text)` | `0.0004` -> `400`, `0.29` -> `290000`, `$1,234.5` -> `1234500000`; refuses `-1`, `abc`, `1e3` and `1.2345678` ("At most 6 decimals") |

Parsing works on the digits as text (pad the fraction to 6 places, join, then one `Number`), so a typed
price is never rounded through a float. `parseQuantity` in `src/lib/format.ts` does the same for tier
bounds and package sizes (`1,000` -> `1000`).

The formatters throw `RangeError` for a value beyond `Number.MAX_SAFE_INTEGER`, the largest integer JavaScript holds
exactly (about $90 trillion in cents), so an amount is never shown rounded.

## Hosting

- The `Dockerfile` has a `node:22` stage that runs `npm ci && npm run build` and copies `frontend/dist` into
  the Maven stage at `src/main/resources/static`. The jar serves it from `classpath:/static`.
- `SpaForwardingController` forwards client-side routes to `/index.html`, so refreshing a deep link such as
  `/customers/42` loads the dashboard instead of a 404. Paths with a dot (files) and the server's own
  prefixes (`/v1`, `/actuator`, `/v3`, `/swagger-ui`, `/assets`, `/error`) are not forwarded. An unknown
  `/v1` path stays a JSON 404 and a missing asset stays a 404.
- The dashboard's files are public (they hold no data). All data comes from `/v1`, which needs a user.
