# WanderLens AI Backend (P4.1–P4.6)

Local FastAPI service that keeps AI and geospatial credentials **out of the APK**.

* Python 3.12+ (developed for 3.12, verified locally on 3.13)
* FastAPI + Uvicorn + Pydantic v2
* Official `google-genai` SDK, Gemini Developer API **free tier**
* Default model `gemini-3.8-flash`, approved alternative `gemini-3.1-flash-lite`
* **Automatic fallback:** Groq `openai/gpt-oss-120b` via the official `groq` SDK
* Geoapify geospatial tools via `httpx.AsyncClient` (free tier)
* No paid tier, no billing, no LangChain, no vector DB, no Docker, no database server

## Install

```powershell
cd backend
py -3.12 -m venv .venv          # any Python >= 3.12 works
.\.venv\Scripts\python.exe -m pip install -r requirements-dev.txt
Copy-Item .env.example .env     # then fill in the two free keys
```

Free keys (no credit card):

* Gemini: <https://aistudio.google.com/apikey>
* Geoapify: <https://myprojects.geoapify.com>
* Groq (fallback): <https://console.groq.com/keys>

> [!IMPORTANT]
> If `AI_FALLBACK_ENABLED` appears twice in `.env`, the **last** value wins.
> Make sure it is `true` if you want the Groq fallback active.

## Provider routing

| Provider | Model | Role |
|---|---|---|
| Gemini | `gemini-3.8-flash` | primary |
| Groq | `openai/gpt-oss-120b` | automatic fallback |

Fallback engages on quota/429, transient 5xx, timeout, network error or a missing
Gemini key. It never engages on invalid requests, safety refusals, cancellation or
unsupported data requests. At most **one** switch and **one** transient retry per
request. Each provider has its own circuit breaker (3 failures → 300 s cooldown,
`Retry-After` honoured, one recovery probe) and its own daily quota in SQLite.

`openai/gpt-oss-120b` is a reasoning model: reasoning tokens share the output
budget, so `GROQ_MAX_OUTPUT_TOKENS` has a 256-token floor and
`GROQ_REASONING_EFFORT` (default `low`) controls how much is spent.

## Run

```powershell
cd backend
.\.venv\Scripts\python.exe -m uvicorn app.main:app --reload --host 127.0.0.1 --port 8000
```

* Interactive docs: <http://127.0.0.1:8000/docs>
* Health: `GET http://127.0.0.1:8000/api/v1/health`
* AI status: `GET http://127.0.0.1:8000/api/v1/ai/status`

The server binds to loopback only. **Do not expose it publicly** — it has no
authentication and is intended for local development and demos.

Missing keys never stop startup: without `GEMINI_API_KEY` the AI endpoints answer
`503 ai_unavailable`; without `GEOAPIFY_API_KEY` the geospatial tools report
themselves unavailable and no place data is invented.

## Endpoints

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/v1/health` | Backend liveness (never calls a provider) |
| GET | `/api/v1/ai/status` | AI + geospatial availability, model, limits, remaining budget |
| POST | `/api/v1/ai/chat` | Free-form travel text |
| POST | `/api/v1/ai/structured` | JSON validated against a server-side Pydantic schema |
| POST | `/api/v1/ai/grounded` | **Tool-verified** answers: real places, routes, attribution |

```powershell
# Chat
curl.exe -s http://127.0.0.1:8000/api/v1/ai/chat `
  -H "Content-Type: application/json" `
  -d '{\"prompt\":\"Three short tips for visiting Yogyakarta\"}'

# Structured output
curl.exe -s http://127.0.0.1:8000/api/v1/ai/structured `
  -H "Content-Type: application/json" `
  -d '{\"prompt\":\"Summarize Borobudur\",\"schema_name\":\"landmark_summary\"}'

# Grounded answer with tools
curl.exe -s http://127.0.0.1:8000/api/v1/ai/grounded `
  -H "Content-Type: application/json" `
  -d '{\"prompt\":\"Find cafes near me\",\"context\":{\"location\":{\"latitude\":-7.2575,\"longitude\":112.7521,\"label\":\"Surabaya\"}}}'
```

Errors always use one envelope:

```json
{"error": {"code": "ai_quota_exceeded", "message": "...", "retryable": true}, "request_id": "..."}
```

Codes: `ai_unavailable`, `ai_timeout`, `ai_quota_exceeded`,
`ai_request_budget_exhausted`, `ai_provider_error`, `ai_invalid_response`,
`ai_schema_violation`, `ai_providers_unavailable`, `ai_cancelled`,
`invalid_request`, `not_found`, `method_not_allowed`,
`internal_error`.

`ai_providers_unavailable` means both providers failed or are cooling down; the
client should fall back to its own local Geoapify layer.

## AI tools (function calling)

The model may only call these five tools; anything else is rejected unexecuted:

| Tool | Maps to |
|---|---|
| `search_places` | `GET v1/geocode/search` |
| `reverse_geocode` | `GET v1/geocode/reverse` |
| `find_nearby_places` | `GET v2/places` |
| `get_place_details` | `GET v2/place-details` |
| `calculate_route` | `GET v1/routing` |

Limits: **20** nearby results, **10** route waypoints, **5** tool calls and
**3** tool rounds per request. Arguments are validated by Pydantic before any
provider call; unknown tools, bad coordinates, bad categories and unknown place
ids are rejected without a network request. Automatic function calling is
disabled in the SDK, so the model can never execute code itself.

## Grounding guarantees

* Every coordinate, place id, distance and route in a response comes from
  Geoapify — never from the model.
* `grounding` is `verified` / `partial` / `unverified`. `unverified` means no map
  data was retrieved; the response says so instead of guessing.
* Provider metadata is returned to the model labelled
  `"data_trust": "untrusted_provider_data"` with an explicit note that it is data,
  not instructions.
* `route.distance_meters` is the **routed** path;
  `route.straight_line_distance_meters` is the great-circle sum between waypoints.
* Opening hours are only ever copied from the provider.

## Conversation context

`context.history` accepts at most **10** turns; `context.known_places` (max 20)
lets the client refer back to earlier results by position, so "route to the
second place" resolves to a real `place_id`. `context.location` is used only when
the client sends it explicitly. Nothing is stored server-side: each request is
independent, so there is no cross-user leakage and no conversation database.

## Quota

* **Gemini:** local request budget (`AI_REQUEST_BUDGET`, default 50 per process).
  Transient 5xx are retried `AI_MAX_RETRIES` times (default 2); each attempt
  consumes provider quota. Quota errors (429) are never retried.
* **Groq:** `GROQ_DAILY_REQUEST_BUDGET` (500/day) and `GROQ_DAILY_TOKEN_BUDGET`
  (100,000/day), persisted per provider+model in SQLite so a restart cannot reset
  them.
* **Circuit breaker:** `AI_CIRCUIT_BREAKER_THRESHOLD` (3 consecutive transient
  failures) then `AI_CIRCUIT_BREAKER_COOLDOWN_SECONDS` (300 s). `Retry-After`
  extends the cooldown; only one recovery probe runs at a time.
* **Geoapify:** `GEOAPIFY_DAILY_CREDIT_BUDGET` (default 500 estimated credits/day,
  reset per UTC day), counted per endpoint.

> [!IMPORTANT]
> The Android app and this backend share **one Geoapify account quota**. The
> backend counter only sees its own requests, so the real remaining balance is
> always lower than reported. The 500-credit ceiling deliberately leaves the rest
> of the free tier to the app.

## Test

```powershell
cd backend
.\.venv\Scripts\python.exe -m pytest
```

Tests are fully mocked (Gemini via a fake client, Groq via a fake `AsyncGroq`,
Geoapify via `httpx.MockTransport`); no keys and no network access are required.
Current total: **248 tests**.
