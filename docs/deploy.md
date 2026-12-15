# Deploy

The app runs on [Railway](https://railway.com) as one service, built from the repository's `Dockerfile`, next
to a Railway PostgreSQL database. The docs site is published to GitHub Pages. Both deploys come from
`main` through GitHub Actions:

| Workflow | When | What |
|---|---|---|
| `.github/workflows/deploy.yml` | CI succeeded on a push to `main` (or a manual run) | `railway up --ci --service app`, then waits until `$APP_URL/actuator/health` is `UP` (5 minutes at most) |
| `.github/workflows/docs.yml` | every push to `main` (or a manual run) | `mkdocs build --strict`, published to <https://samiba10.github.io/usage-billing-engine/> |

`railway up --ci` uploads the checkout, streams the image build and fails the job if the build fails.
`railway.json` points Railway at the `Dockerfile`. It also sets `/actuator/health` as the health check, so
the previous version keeps serving until the new one answers.

## The `prod` profile

Railway runs the app with `SPRING_PROFILES_ACTIVE=prod` (`src/main/resources/application-prod.yml`).

- **Secrets come from the environment.** None of them has a default.
- **The dev users are replaced.** The `admin` and `viewer` users get their passwords from BCrypt hashes,
  so plain passwords are never stored anywhere.
- **`ProdSettingsCheck` stops the start-up** before any bean is created, and names every problem in one
  message. It refuses to start when:
  - a variable below is missing or blank;
  - a password hash is not a BCrypt hash (a plain password pasted by mistake);
  - `INGESTION_API_KEY` is the dev key `dev-ingestion-key`.

For example: `The prod profile cannot start: missing ADMIN_PASSWORD_HASH`.

`ProdProfileTest` proves both sides:

- The app starts with every variable, the dev passwords and the dev key are refused, and the configured
  ones work.
- It refuses to start in each failure case above.

| Variable | Value on Railway |
|---|---|
| `SPRING_PROFILES_ACTIVE` | `prod` |
| `DB_URL` | `jdbc:postgresql://${{Postgres.PGHOST}}:${{Postgres.PGPORT}}/${{Postgres.PGDATABASE}}` |
| `DB_USER` | `${{Postgres.PGUSER}}` |
| `DB_PASSWORD` | `${{Postgres.PGPASSWORD}}` |
| `ADMIN_PASSWORD_HASH` | BCrypt hash of the admin password (below) |
| `VIEWER_PASSWORD_HASH` | BCrypt hash of the viewer password; this one is published with the live demo |
| `INGESTION_API_KEY` | a long random key, e.g. `openssl rand -hex 24` |
| `PORT` | set by Railway; the app listens on `${PORT:8080}` |

`${{Postgres.X}}` is Railway's reference syntax. Railway fills it in from the PostgreSQL service, named
`Postgres`, and keeps it in step when the database's credentials change.

### Making a BCrypt hash

`htpasswd` ships with macOS (and with `apache2-utils` on Linux):

```bash
htpasswd -bnBC 10 "" 'the-password' | tr -d ':\n'; echo
```

It prints `$2y$10$` and 53 more characters. Paste that whole line as the variable's value. Spring's
`BCryptPasswordEncoder` accepts `$2a$`, `$2b$` and `$2y$` hashes. That was checked with a hash made this way.

## One-time setup (Sami's account)

1. **Railway project**:
    - Create a new project.
    - Add a **PostgreSQL** database. Keep the service name `Postgres`: the `DB_*` references above use it.
    - Add an **empty service** named `app`. The workflow deploys to it; it does not need to be connected to
      GitHub.
    - On `app`, set the variables in the table above.
    - Under Settings -> Networking, generate a public domain.
2. **Railway token**: Project Settings -> Tokens -> create a token for the `production` environment.
3. **GitHub**, repository Settings:
    - Secrets and variables -> Actions -> **secret** `RAILWAY_TOKEN` = the token from step 2.
    - Secrets and variables -> Actions -> **variable** `APP_URL` = `https://<domain from step 1>`, no
      trailing slash.
    - Pages -> Build and deployment -> Source: **GitHub Actions**.
4. Merge to `main`, or run the Deploy workflow by hand (Actions -> Deploy -> Run workflow).

No secret is in the repository. The token lives only in GitHub. The passwords exist only as hashes on
Railway.

## Costs

Railway bills a monthly plan plus usage (CPU, memory, disk, egress). The current prices are at
<https://railway.com/pricing>. This deployment is one small app and one small database. GitHub Pages
is free for a public repository.

## Live

Pending the first deploy. When it is live, this section will hold:

- the URL;
- the viewer login;
- the measured checks: health, a simulator run and a short `ingest-batch` run, also in
  [Benchmarks](benchmarks.md).
