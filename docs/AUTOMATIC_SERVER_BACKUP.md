# Automatic account backup and reinstall recovery

The production Android endpoint remains `https://dashboard.coachforlife.in/api/callflow/`.
The backend is the active Coolify CFLDashboard service, GitHub repository `yogeshkukadiya92-stack/CFLdashboard`.
The separate Call App / callflow-platform service is not used by this app's existing accounts.

## Behavior

- Changes to calls, notes and follow-ups schedule a network-constrained background backup. Foreground entry, login and periodic sync also reconcile backup.
- `GET /backup` restores account records before uploading local records. An empty installation never deletes/replaces server records.
- `POST /backup` accepts batches of up to 100 changed records, with deterministic row hashes on the device and idempotent row keys on the server.
- Account and tenant ownership come from the authenticated token, never a request's row contents. An account-binding header and a local account lock protect account switches during in-flight sync.
- Notes and reminders without an assigned CRM lead are included. Selected-SIM privacy still excludes unrelated personal call history; calls explicitly carrying business notes/reminders remain recoverable.
- Durable PostgreSQL rows preserve follow-up completion/cancellation status. Empty uploads cannot erase existing records; older follow-up versions cannot replace newer ones.
- Paginated download cursors and per-record upload acknowledgements resume interrupted work. Failed uploads keep device data and show pending status.
- Reinstall/sign-in resets the download cursor and restores missing data automatically. No document picker or manual restore is required.
- Passwords, access/refresh tokens, and device-registration secrets are excluded.

The app must complete its first server backup before uninstalling. No system can recover records removed while they exist only on an offline device. Settings shows pending/completed status and the last completed backup time.

## Contract

The current transport supports Room schema 9. A future schema change must coordinate server/client backup compatibility rather than changing this contract silently.
Records are account scoped and merged by table/id with a client update timestamp; the server assigns independent monotonic revisions for pagination. This archive is not an alternate authorization path for CRM mutations.
The backup endpoint does not truncate history to the legacy CRM connector's capped call-report arrays.

## Validation

- 128 Android unit tests passed, including fresh-install recovery, unassigned notes/reminders, completion status, retry deduplication, account-switch fencing and selected-SIM exclusions.
- 9 checks ran against isolated real PostgreSQL: ownership isolation, immutable retries, no empty overwrite, stale-state protection, bounded pagination and atomic input validation.
- 5 requests against the built production Next server checked authenticated upload, fresh-token download, unauthenticated rejection, account isolation and spoofed-account rejection.
- 3 server record-validation tests passed; TypeScript checking and the production build passed.
- APK 1.14.3 (code 22) uses the same application id and signing certificate as the previous APK, allowing an in-place update.

Backend implementation commit: `69b2e6f7e78eaeef0fcef9db476864b4a606bc0d`.

Production deployment succeeded in Coolify. The live backup endpoint returns authenticated-only JSON (401 without a token); the login page remains healthy (200).

## Android 1.15.2 reliability changes

- Foreground edits request an immediate, conflated upload pass; an edit during an upload queues another pass.
- Network-constrained WorkManager backups survive process exit and retry failures. A separate periodic backup job runs independently of CRM lead/outbox sync, including when no new edit wakes the app.
- Upload completion checks both the dirty generation and a fresh database snapshot. Delayed Room notifications cannot produce a false “all backed up” status.
- Incoming newer reminders replace older pending copies, while newer local completion/cancellation state is preserved.
- Settings displays the calls, notes and follow-ups in the last completed backup and its completion time. Account switches clear the previous account's summary.
- The call history and reports include records beyond the latest 250 calls; All time shows older restored calls, and their note/name summaries are available too.
- A real HTTP round-trip test uploads 285 calls, 311 notes and a completed follow-up, retries a server failure, then recreates Room and backup preferences from scratch and restores all 597 records across multiple pages.

Install the update over the existing app first. Keep the phone online until Settings reports the backup completed before uninstalling. Offline edits that have not yet reached the server cannot survive uninstall. Sign back in to the same dashboard and account to restore automatically.

Validation for 1.15.2: all 138 Android unit tests passed, with no failures or errors.
