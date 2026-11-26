# Live verification complete — 2026-11-10

Supabase-backed personal signup is live at https://dashboard.coachforlife.in/api/callflow/. A live smoke test successfully created a reserved example.com test account, logged in, read sync/availability/engagement/performance/shift endpoints and rejected duplicate signup. Test tenant: 06ddd1c1-ac5c-48ec-9da3-ca6504830b38. No real user data was used.

Supabase Kong and Auth are healthy. The startup issue was resolved by running docker compose up -d for only /data/coolify/services/hzt9a5hd6bbkmjoyewq845ml after analytics became healthy, then attaching coolify-proxy to that service network. HTTPS certificate validation now succeeds. GOTRUE_MAILER_AUTOCONFIRM is true as explicitly approved by the user; signup does not verify email ownership. No TLS validation was disabled.

Backend deployed commit: 209ae0f. Full production build and TypeScript check, six backend tests, seven Android auth tests, and production-build local HTTP integration tests passed. Local integration also verified one account cannot see another account's calls or stages. Existing company logins keep the legacy authentication path.

Android code contains the signup UI and automatic login, but no new distributable APK was built or installed. Real-device testing and Play Store publication remain separate. Personal workspaces start without company leads; the app's existing manual-lead-creation restriction remains unchanged.

Supabase settings: CALLFLOW_AUTH_PROVIDER=supabase; CALLFLOW_SUPABASE_URL=https://supabasekong-hzt9a5hd6bbkmjoyewq845ml.13.140.130.27.sslip.io; CALLFLOW_SUPABASE_ANON_KEY is configured privately in Coolify. No service-role key is used.

Release code is preserved in the remote main and codex/supabase-personal-signup branches and the local callflow-supabase-release.bundle. Do not deploy the stale whole CFLdashboard-source checkout over latest main. Local disposable test servers and PostgreSQL were stopped after validation.

---
Historical progress notes, superseded by the completed verification above:

# Supabase signup update — 2026-11-10

The current integration uses Supabase Auth for new personal email accounts. Signup immediately logs in when Supabase email auto-confirm is enabled. The owner explicitly approved this setting on 2026-11-10; it does not verify email ownership. Every signup provisions a separate workspace, membership, stages and dispositions. Existing company accounts keep their login behavior.

Backend release commit: 209ae0f in CFLdashboard main, prepared from the latest live commit in /tmp/callflow-supabase-live. A portable copy is saved in callflow-supabase-release.bundle. Do not deploy the entire older CFLdashboard-source checkout over the current live repository.

Coolify Supabase resource hzt9a5hd6bbkmjoyewq845ml was created and deployment started. The active CFL backend has CALLFLOW_AUTH_PROVIDER, CALLFLOW_SUPABASE_URL and the public anonymous key configured. No service-role key is used. Backend commit 209ae0f deployed successfully (Coolify reports 32m19s duration). POST /api/callflow/auth/signup returns 400 for invalid input and 503 for a valid live smoke signup as of 2026-11-10 16:53 UTC. Supabase public HTTPS still presents the Traefik default certificate. Live signup is NOT ready. Coolify also shows configuration changes not applied, so verify runtime auth env and redeploy/restart after Supabase is healthy.

Supabase analytics internal GET http://127.0.0.1:4000/health returned 200 with status ok, despite the stale unhealthy status. A second Deploy was queued after first startup stopped at the analytics dependency. Inspect startup logs and start remaining services, then resolve public TLS and run /tmp/callflow-live-signup-smoke.mjs.

Browser access disconnected after a long host sleep/time jump. Both reattaching the existing tab and resetting the browser tool failed with debugger unattached; native Chrome screenshot was blank. The user was asked to unlock the Mac and restore Chrome browser access. No further permissions are needed for email auto-confirm: the user already explicitly approved it.

The backend production build, full TypeScript check and six backend tests passed. Tests cover real PostgreSQL tenant isolation, duplicate signup rollback, session revocation and prevention of local password fallback for Supabase accounts. All seven Android auth unit tests passed, including confirmation-required signup without a login attempt. A production-build HTTP integration test with local PostgreSQL and a mock Supabase endpoint passed signup, login, duplicate signup, sync, availability, engagement, performance and shift summary. No updated distributable APK has been built or installed.

Personal workspaces start empty. Manual lead creation remains restricted by the existing Android app, and company introduction sessions are unavailable to personal accounts. Phone/call usage and per-account backup remain available. Play Store publishing is a separate pending task.

---
Historical local-password implementation notes (superseded by Supabase above):

# Personal workspace signup — 2026-11-10

## Behavior

Login offers “New here? Create your own workspace”. Required fields: name, workspace name, email, password (8–128 characters), confirmation. Submission is guarded against double taps. Successful creation clears passwords and returns the email to login. Existing login/session storage and account-switch cleanup are reused.

POST `/api/callflow/auth/signup` accepts `name`, `workspaceName`, `email`, `password`; returns 201 `{ "created": true }`. Invalid input: 400; existing account: 409; shared hourly signup limit: 429; unavailable database/schema/service: 503. No account/session is fabricated in demo mode. Unsupported third-party CRM connectors report signup unavailable.

Creation runs in one transaction: user with salted scrypt hash, random company UUID/slug, salesperson membership, personal settings, zero-charge manual billing profile, six stages, nine dispositions, audit entry. User-supplied tenant/role fields are ignored. It grants no access to existing companies and no manager/owner privileges. Database uniqueness handles simultaneous requests for one email. Legacy dashboard emails are reserved to avoid shadowing existing login accounts.

## Deployment

Backend source: `CFLdashboard-source`. Apply the existing migration runner including `011_public_signup.sql` to the target server before deploying the updated backend. All prior platform migrations are prerequisites. The default Android connection is the CFL backend. A different connector must implement the same signup API independently.

This change is local; no production deployment or distributable APK has been made. Personal signup has no email/OTP verification, Google sign-in, or self-service password reset. Password-reset support remains the existing support-request flow. Public launch still needs a deployed-server signup/login check, real-device UI testing and the separate Play Store readiness work.

## Validation

- Android compilation and all six auth unit tests passed (three signup, three existing login/error checks).
- Five backend tests passed with real PostgreSQL under a non-superuser role.
- Direct API checks passed for 201 creation, 409 duplicate, 400 invalid/malformed input, 413 payload size and 429 shared rate limit.
- Targeted TypeScript checking of changed backend files passed using the project dependency versions. Full-project checking was blocked reading existing local dependency files; it is not claimed as passed.
- Backend input and real PostgreSQL tests cover account creation, duplicate rollback, concurrent duplicate signup, password hashing, login, device-session rotation, default setup, and row-level isolation of memberships/leads. Run on a disposable migrated non-superuser database:
  `CALLFLOW_SIGNUP_TEST_DB=postgresql://... node --experimental-strip-types --loader ./tests/signup-node-loader.mjs --test tests/callflow-signup.test.ts tests/app-sessions.test.ts`
- Migration 001 through 011 applied successfully to isolated local PostgreSQL.
- No Android device was connected during verification.
