# P10.1 Authentication — Implementation Report

## 0. P9 checkpoint and merge

| Step | Result |
| --- | --- |
| P9 commit | `a248182` — `feat: implement persistent travel collection and traveler profile` on `feat/p9-travel-collection` |
| Push | `feat/p9-travel-collection` created on origin |
| Ancestry | `git merge-base --is-ancestor origin/main HEAD` → exit 0, so the merge was a clean **fast-forward** |
| Merge | `main` fast-forwarded `8c0cf36..a248182` — no merge commit, no conflict, no remote change discarded |
| Gates on `main` | backend **444 passed**; `assembleDebug`, `testDebugUnitTest` (450 tests) and `lintDebug` clean |
| Push | `8c0cf36..a248182 main -> main`; local and remote `main` both resolve to `a248182fe12d658e7902f2d8dccd093ee635b232` |
| P10 branch | `feat/p10-finalization`, base commit `a248182` (the updated `main`) |
| Earlier branches | kept, nothing deleted |

P9 acceptance status is recorded honestly: automated gates are green and the database survived a
force-stop on-device, but interactive save/restore acceptance was never performed because the
device's MIUI build rejects shell input injection. No manual verification evidence is claimed.

## 1. Architecture

```
Android                                    Backend (127.0.0.1)
─────────                                  ────────────────────
AuthScreen / AuthViewModel
  └── AuthRepository (BackendAuthRepository)
        ├── AuthApi  ── OkHttp + BearerInterceptor ──►  /api/v1/auth/{register,login,logout,me,change-password}
        └── SessionManager                          ──►  AuthService
              └── TokenVault (Keystore AES-GCM)           ├── AuthStore   (sqlite3, own file)
                                                          ├── security    (argon2-cffi)
Workspace (account UUID | guest)                          └── Throttle    (auth_throttle table)
  ├── WanderLensDatabase (per-workspace file)
  ├── PreferenceProfileStore (per-workspace file)
  └── avatar directory (per-workspace)
```

`AiBackendClientFactory.tokenProvider` is the single hook that makes every AI request carry the
session; Geoapify and MapTiler clients are separate OkHttp instances and never see the token.

## 2. Database schema (`backend_auth.sqlite3`)

Versioned with `PRAGMA user_version` and an explicit migration dict; `initialize()` applies only
pending migrations, so accounts survive a restart and are never reset. `PRAGMA foreign_keys = ON`
per connection. A relocated backend needs this file to be durable storage.

```sql
users(id TEXT PK, email TEXT NOT NULL UNIQUE, password_hash TEXT NOT NULL,
      created_at TEXT NOT NULL, updated_at TEXT NOT NULL)

auth_sessions(id TEXT PK, user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
              token_hash TEXT NOT NULL UNIQUE, created_at TEXT NOT NULL,
              expires_at TEXT NOT NULL, revoked_at TEXT)

auth_throttle(scope TEXT, key TEXT, window_start TEXT, attempts INTEGER NOT NULL DEFAULT 0,
              PRIMARY KEY (scope, key, window_start))
```

Indexes: `idx_auth_sessions_user`, `idx_auth_sessions_expiry`. All SQL is parameterized. This file
is git-ignored (`*.sqlite3`) and is a **different** database from `backend_quota.sqlite3`.

## 3. API contracts

| Endpoint | Auth | Success | Errors |
| --- | --- | --- | --- |
| `POST /api/v1/auth/register` | public | `201` session | `409 email_already_registered`, `422 invalid_request`, `429 rate_limited` |
| `POST /api/v1/auth/login` | public | `200` session | `401 invalid_credentials`, `429 rate_limited` |
| `POST /api/v1/auth/logout` | bearer | `200 {message}` | `401 unauthenticated` |
| `GET /api/v1/auth/me` | bearer | `200 {id,email,created_at,updated_at}` | `401 unauthenticated` / `session_expired` |
| `POST /api/v1/auth/change-password` | bearer | `200` replacement session | `401`, `422`, `429` |

Session payload: `{token, token_type:"bearer", expires_at, user{…}}`. No response model has a
field for a password hash or a token hash. All routes appear in `/openapi.json`.

## 4. Password and session security

- **Argon2id** via `argon2-cffi`: `m=19456 KiB` (19 MiB), `t=2`, `p=1`, 32-byte hash, 16-byte
  library salt. Stored format starts `$argon2id$…`, verified by tests.
- Policy: 15–128 characters measured in code points, no composition rules, spaces and Unicode
  accepted, never trimmed or truncated, plus an exact-match common-password denylist.
- Hashing runs off the event loop with an `asyncio.Semaphore(2)` concurrency bound.
- Emails are normalized (`strip` → NFC → `casefold`) before storage and lookup, so the UNIQUE
  constraint is the duplicate check and a race cannot create two accounts.
- Tokens: `secrets.token_urlsafe(32)`; only `sha256(token)` is stored. 30-day absolute expiry.
  Expired, revoked, unknown and malformed tokens are separate codes but all 401.
- Change-password revokes every session then mints a replacement, so a stolen token dies with the
  old password. Session state is checked on every protected request.
- Unknown account: `spend_dummy_verification` runs a real Argon2 verify against a fixed hash, so
  timing does not reveal existence; the response is byte-identical to a wrong password.
- Throttling: failure counters per `(scope, key, window)`; `register_ip` 10/h, `register_email`
  5/h, `login_ip` 20/15 min, `login_email` 8/15 min. Typed `429 rate_limited` with
  `retry_after_seconds`. The client IP is the transport peer; `X-Forwarded-For` is ignored.
- Logging: `RedactingFilter` already scrubs registered secrets and `Bearer …`; the auth flow logs
  no password or token, and a test asserts neither appears in captured records.

## 5. Android authentication

- `TokenVault` — Android Keystore key `wanderlens_session_key` (AES-256-GCM, no user-auth prompt),
  ciphertext + IV in app-private `files/session.bin`; `allowBackup="false"`. Never Room, DataStore,
  SharedPreferences or logs.
- `SessionManager` — in-memory source of truth plus encrypted persistence; expired or corrupt
  payloads are cleared on read rather than restored.
- `AuthViewModel` states: `Initializing`, `Unauthenticated`, `Authenticated(offline)`,
  `SessionExpired`. `/auth/me` is verified once when a stored session exists; **only** an explicit
  401 clears it. A network failure keeps the account signed in offline.
- `BackendAuthRepository.mapError` reads the backend `code` first, HTTP status second. Cancellation
  is always rethrown.
- Forms validate locally before the round trip, disable the submit button while in flight (a second
  tap is provably ignored), are scrollable and `imePadding`-safe, and use password visual
  transformation with a Show/Hide toggle.

## 6. Account data isolation

| Resource | Guest | Account |
| --- | --- | --- |
| Room file | `wanderlens.db` (legacy name) | `wanderlens_<uuid>.db` |
| DataStore | `wanderlens_profile` | `wanderlens_profile_<uuid>` |
| Avatar dir | `files/avatar` | `files/avatar_<uuid>` |

Nothing is keyed to an email. `WanderLensDatabase.get(context, workspace)` keeps **one** open
database and closes the previous file when the workspace changes. Logout clears the workspace's
`ViewModelStore` first (cancelling account-owned jobs and narration), then closes the database, then
reopens under the next workspace, so a stale async response cannot write into another account.
Guest and account data are mutually invisible; **no data is deleted on logout**.

This is application-level local isolation, **not** encrypted multi-user storage against a rooted
device — stated plainly rather than dressed up.

## 7. Legacy P9 data

The pre-authentication database and DataStore keep their original file names, which makes them the
guest workspace by construction. **Continue as Guest** opens exactly the data that was already
there: no migration, no rename, no deletion. Guest mode does not call authenticated AI endpoints.
There is deliberately no guest→account transfer. "Clear all local travel data" and "Reset profile"
act on the **current** workspace only.

## 8. Verification (executed)

| Command | Result |
| --- | --- |
| `cd backend; .\.venv\Scripts\python.exe -m pytest` | **444 passed** (404 pre-existing + 40 auth) |
| `.\gradlew.bat :app:testDebugUnitTest` | **450 passed** (422 pre-existing + 28 auth/workspace) |
| `.\gradlew.bat :app:assembleDebug` | PASS |
| `.\gradlew.bat :app:lintDebug` | **0 errors**, 23 warnings (all pre-existing: targetSdk, AGP version, two `ModifierParameter`, `DataExtractionRules`, `UseKtx`, dependency-version advisories) — none in a P10.1 file |

Gradle note: the shell had both `ANDROID_PREFS_ROOT` and `ANDROID_USER_HOME` set, which AGP 9.3.3
rejects outright. Building after `Remove-Item Env:ANDROID_PREFS_ROOT` succeeded; this is an
environment quirk, not a code change.

### Live endpoint verification

Backend started with `python -m uvicorn app.main:app --port 8000`, disposable account only:

```
register: OK id=fe4a0e8f-9c08-432f-b5fa-ca870d2068d9 email=p10.test.2060158662@example.test
me: p10.test.2060158662@example.test
dup: rejected 409                    (re-register with the same email, different casing)
noauth: rejected 401                 (POST /ai/chat without a token)
login: OK token-differs=True
change-password: OK new-token-issued=True
old token: revoked 401
new token valid: p10.test.2060158662@example.test
logout: revoked 401
```

### APK

`app/build/outputs/apk/debug/app-debug.apk` — built and installed (`adb install -r` → `Success`).
App launch and interactive sign-in were **not** verified by shell: the MIUI build blocks input
injection, so acceptance is the project owner's step.

## 9. Manual acceptance checklist

1. Fresh install → the sign-in screen appears; **Continue as Guest** opens the existing P9 data.
2. Create an account; the app enters the tab UI with an empty collection, guest data untouched.
3. Save a place, add a trip stop → sign out → sign in again: the data is still there.
4. Sign in as a second account: the first account's places and trips are absent.
5. Change the password: other sessions end, this one continues with a new token.
6. Sign out → sign in as guest: the original P9 collection is intact.
7. Stop the backend, reopen the app with a valid session: still signed in and usable locally, with
   AI actions reporting the backend is unreachable.
8. Profile → Sign out asks for confirmation; Profile still shows the account email while signed in.
9. Rotate the device with the keyboard open on the login form: fields and the button stay reachable.
10. Try a 14-character password: rejected locally before any network call.

## 10. Remaining limitations

- Email ownership is **unverified**; nothing sends mail.
- No password recovery, no MFA, no OAuth/Social sign-in, no account deletion endpoint.
- Account data is device-local: uninstall or "clear app data" removes it, by design.
- Backend deployment needs durable storage for `backend_auth.sqlite3` and HTTPS for release
  traffic; cleartext HTTP remains debug-only and loopback-restricted.
- Server-side revocation cannot be observed offline; a locally unexpired session keeps working
  against its own local collection until the backend answers.
- Session lifetime is a flat 30 days with no refresh or sliding renewal.
- Throttling is fixed-window and in the auth database, not a distributed rate limiter.
- `AGENTS.md`, `ROADMAP.md` and `README.md` are updated; the backend README section for auth
  remains in `README.md`.

## 11. Git status

Branch `feat/p10-finalization`, base `a248182`. All P10.1 work is **uncommitted** by instruction:
no commit, push or merge has been made for P10. `backend_auth.sqlite3`, `.env`, `local.properties`,
`.venv`, build output and `.artifacts` remain untracked/ignored.
