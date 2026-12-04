# Platform Administrator Operations

How to safely run the two one-off administrative jobs for the GymFlow backend:

1. **Bootstrap** — create the very first `SUPER_ADMIN`.
2. **Emergency recovery** — reactivate one, explicitly identified inactive `SUPER_ADMIN`.

Both are **one-off, non-web jobs**. They are never part of normal web-service startup.

---

## 0. Safety model (read first)

| Property | How it is guaranteed |
|---|---|
| Never runs on normal startup | Both jobs need two opt-ins: the dedicated `bootstrap` Spring profile **and** an explicit `enabled=true` flag. |
| No HTTP server | `application-bootstrap.yml` sets `spring.main.web-application-type: none`. |
| Demo data never seeded | `application-bootstrap.yml` hard-sets `gymflow.seed.enabled: false`, overriding any `SEED_ENABLED` value. |
| Exits after the operation | The jobs are `ApplicationRunner`s; the context closes and the JVM exits. |
| Non-zero exit on failure | `BackendApplication.main` catches the failure and calls `System.exit(1)`. |
| No secrets in logs | Passwords and password hashes are never logged — only the email and the outcome. |
| Concurrency-safe | `pg_advisory_xact_lock` around create-if-absent, backed by the `ux_users_email` unique constraint. |
| Passwords hashed | BCrypt (`BCryptPasswordEncoder`, strength 10). |

> **Enable exactly one job at a time.** Both read `GYMFLOW_ADMIN_EMAIL`; enabling both in the same
> run makes them share the target email.

---

## 1. Bootstrap — create the first platform administrator

### When to use

- The database has **no** `SUPER_ADMIN` yet (first deployment / fresh environment).

### Required configuration

| Variable | Required | Meaning |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | yes | Must include `bootstrap` (and the environment profile, e.g. `prod`). |
| `GYMFLOW_ADMIN_BOOTSTRAP_ENABLED` | yes | Must be `true` to arm the job. |
| `GYMFLOW_ADMIN_EMAIL` | yes | Email of the administrator to create. Validated; lower-cased. |
| `GYMFLOW_ADMIN_PASSWORD_HASH` | preferred | A **BCrypt** hash of the password. Takes precedence when set. |
| `GYMFLOW_ADMIN_PASSWORD` | fallback | Plaintext password; validated and hashed at runtime. Use only when a hash is impractical. |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | yes | Target database (same as the normal service). |

**Password policy** (only applied to the plaintext form): minimum 12 characters, must contain
upper case, lower case, a digit and a symbol, must not equal the email, and must not be a
well-known placeholder value.

### Generate a BCrypt hash (recommended)

Prefer a hash so the plaintext password never exists in the job's environment. Any BCrypt
generator works, for example:

```bash
# Using the Spring Security CLI is easiest; alternatively use htpasswd:
htpasswd -bnBC 10 "" 'Your-Strong-Passphrase!' | tr -d ':\n'
# Produces a value starting with $2y$10$ ...
```

The job accepts `$2a$`, `$2b$` and `$2y$` hashes.

### Run it

```bash
SPRING_PROFILES_ACTIVE=bootstrap,prod \
GYMFLOW_ADMIN_BOOTSTRAP_ENABLED=true \
GYMFLOW_ADMIN_EMAIL=admin@example.com \
GYMFLOW_ADMIN_PASSWORD_HASH='$2y$10$.....................................................' \
DB_URL='jdbc:postgresql://<host>:5432/<db>' \
DB_USER='<user>' DB_PASSWORD='<pass>' \
java -jar target/gymflow-backend-0.0.1-SNAPSHOT.jar
```

Local development (H2 / local Postgres) works the same way — just drop the `prod` profile:

```powershell
$env:SPRING_PROFILES_ACTIVE = "bootstrap"
$env:GYMFLOW_ADMIN_BOOTSTRAP_ENABLED = "true"
$env:GYMFLOW_ADMIN_EMAIL = "admin@example.com"
$env:GYMFLOW_ADMIN_PASSWORD = "Str0ng-Passphrase!"
.\mvnw.cmd spring-boot:run
```

### Behaviour matrix (what the job does)

| Existing condition | Result | Exit code |
|---|---|---|
| No `SUPER_ADMIN` exists | Creates the initial administrator | `0` |
| An **active** `SUPER_ADMIN` exists | No-op (nothing changes) | `0` |
| Configured email belongs to an `OWNER`/`STAFF` | Fails loudly, account untouched | `1` |
| Configured email belongs to an **inactive** `SUPER_ADMIN` | Fails loudly (use Recovery) | `1` |
| All `SUPER_ADMIN` accounts are inactive | Fails loudly (use Recovery) | `1` |
| Email missing/invalid, or password missing/weak | Fails loudly | `1` |

### Hard prohibitions (enforced by the code)

- Never promotes an `OWNER`/`STAFF` account.
- Never reactivates an existing account.
- Never resets an existing administrator's password.
- Never exposes a registration endpoint.

---

## 2. Emergency recovery — reactivate one inactive SUPER_ADMIN

### When to use

- The only `SUPER_ADMIN` is locked out because their account was deactivated (e.g. a
  disable-by-mistake incident), and you must restore access.

This is **completely separate** from bootstrap: its own flag, its own code path, and it never
creates an account.

### Required configuration

| Variable | Required | Meaning |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | yes | Must include `bootstrap`. |
| `GYMFLOW_ADMIN_RECOVERY_ENABLED` | yes | Must be `true` to arm the job. |
| `GYMFLOW_ADMIN_EMAIL` | yes | Email of the **already-existing** `SUPER_ADMIN` to reactivate. |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | yes | Target database. |

No password is required or accepted.

### Run it

```bash
SPRING_PROFILES_ACTIVE=bootstrap,prod \
GYMFLOW_ADMIN_RECOVERY_ENABLED=true \
GYMFLOW_ADMIN_EMAIL=admin@example.com \
DB_URL='jdbc:postgresql://<host>:5432/<db>' \
DB_USER='<user>' DB_PASSWORD='<pass>' \
java -jar target/gymflow-backend-0.0.1-SNAPSHOT.jar
```

### What it does

1. Resolves the account by the **exact configured email** (never "the first admin").
2. Refuses anything that is not already a `SUPER_ADMIN` (so `OWNER`/`STAFF` can never be promoted).
3. Captures the previous `active` state.
4. Revokes **all** refresh tokens for that administrator.
5. Reactivates the row via a role-guarded update.
6. Writes one `admin_audit_log` row: `action = ADMIN_RECOVERY`, `actor_type = SYSTEM`.

Steps 4–6 run in **one application transaction**. If any step fails, the whole thing rolls back —
no partial "recovered" marker is ever left behind. The failure is recorded by the operational log
and a non-zero exit code instead.

### Behaviour

| Condition | Result | Exit code |
|---|---|---|
| Target email is an inactive `SUPER_ADMIN` | Reactivated; refresh tokens revoked; audited | `0` |
| Target email is an already-active `SUPER_ADMIN` | Safe no-op recovery; tokens revoked; audited (`ALREADY_ACTIVE`) | `0` |
| Target email is an `OWNER`/`STAFF` | Refused, account untouched | `1` |
| Target email does not exist | Refused | `1` |
| Email missing/invalid | Refused | `1` |

The job is **idempotent / retry-safe**: re-running after an interruption is harmless.

### Access tokens

Access tokens are stateless. A previously issued access token is **not** silently trusted after
recovery — `AdminAccessGuard` re-checks the account status on every request, so its behaviour is
unchanged (a token issued to a disabled account is still rejected until the account is active).

---

## 3. Reading the outcome

- **Exit code `0`** → the operation completed (created / no-op / recovered).
- **Exit code `1`** → the operation failed or was refused. Inspect the logs:
  - Bootstrap: `Admin bootstrap: ...`
  - Recovery: `Admin recovery: ...` / `Admin recovery attempt FAILED for <email>: <reason>`

Confirm the result in the database:

```sql
-- the administrator exists, is active and is a SUPER_ADMIN
select email, role, active from users where role = 'SUPER_ADMIN';

-- recovery left exactly one audit row per run
select action, actor_type, actor_email, details, created_at
from admin_audit_log
where action = 'ADMIN_RECOVERY'
order by created_at desc;
```

## 4. Deployment notes

- On Render (or similar), run each job as a **one-off Job**, not the web service — the web service
  must never carry the `bootstrap` profile.
- Because the `prod`/`production` profile may also be active, `StartupSecurityCheck` still runs and
  is **fatal** when placeholder JWT/internal secrets are present. Supply real secrets for the job
  environment, or omit the `prod` profile if the target database is not production.
- Rotate the administrator password afterwards if the plaintext form was used, since it was part of
  the job environment.
