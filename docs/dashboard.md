# Dashboard

A React app for a billing-ops person: customers, invoices, plans, reconciliation and events. It lives in
`frontend/` and is served by the Spring Boot app itself (ADR-12): one deployable, one origin, no CORS.

Task 11 builds the foundation (login, layout, hosting, routes). The screens come in Tasks 13-16; until then
each route shows a placeholder.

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

## Hosting

- The `Dockerfile` has a `node:22` stage that runs `npm ci && npm run build` and copies `frontend/dist` into
  the Maven stage at `src/main/resources/static`. The jar serves it from `classpath:/static`.
- `SpaForwardingController` forwards client-side routes to `/index.html`, so refreshing a deep link such as
  `/customers/42` loads the dashboard instead of a 404. Paths with a dot (files) and the server's own
  prefixes (`/v1`, `/actuator`, `/v3`, `/swagger-ui`, `/assets`, `/error`) are not forwarded. An unknown
  `/v1` path stays a JSON 404 and a missing asset stays a 404.
- The dashboard's files are public (they hold no data). All data comes from `/v1`, which needs a user.
