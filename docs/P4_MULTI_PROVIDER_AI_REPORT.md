# P4 Multi-Provider AI Fallback — Report

Status: **implemented, 248 backend tests passing, live-verified.**
Scope: Groq adapter, provider routing, circuit breaker, persistent quotas, config
and API metadata. No Android source file was modified. No commit/push/merge.

---

## 1. Live results

### 1.1 Groq model availability (verified live)

```
MODEL COUNT: 11
  openai/gpt-oss-120b: AVAILABLE
  qwen/qwen3.8-27b:    AVAILABLE
```

### 1.2 Live Groq capability checks

| Check | Result |
|---|---|
| Text generation | ✅ `"Surabaya is known as Indonesia's major port city..."` — `prompt=264 output=67 reasoning=30 total=331`, `finish=stop` |
| Structured output (strict JSON schema) | ✅ validated `LandmarkSummary`: name/city/summary/best_time_to_visit/5 tips — `total=642`, `reasoning=38` |
| Native function calling | ✅ returned `find_nearby_places{"categories":["cafe"],"latitude":-7.2575,"longitude":112.7521}` |
| Grounded tool loop (Groq + real Geoapify) | ✅ `grounding=verified`, **10 real places**, 1 Geoapify credit, answer cited a real provider `place_id` and street address |
| Automatic fallback (simulated Gemini 503) | ✅ `provider=groq`, `fallback_used=true`, `attempts=[gemini, groq]`, gemini called exactly **2×** (1 attempt + 1 retry), quota counted per provider (gemini 2 req / groq 1 req, 305 tok) |
| Automatic fallback (real exhausted Gemini) | ✅ live `/ai/chat` returned `provider=groq, fallback_used=true, model=openai/gpt-oss-120b, text=OK` |

> [!NOTE]
> **No additional Gemini requests were issued to test the fallback.** Gemini's
> free daily quota is still exhausted from the previous phase, so the "simulated
> 503" path was exercised with a stub primary and the **real** Groq adapter. The
> later live `/ai/chat` call then hit the genuinely exhausted Gemini and fell back
> to Groq on its own — an unplanned but genuine end-to-end confirmation.

### 1.3 Integration findings from live testing

1. **`gpt-oss-120b` is a reasoning model.** A 16-token budget produced *empty*
   content (all 16 tokens were reasoning). Fixed with a 256-token floor plus
   configurable `reasoning_effort` (default `low`), and empty content is now a
   typed error rather than an empty string.
2. **Reasoning tokens are reported separately** and mapped to
   `usage.thought_tokens`, so cost is visible.
3. **Tool calling and strict structured output are mutually incompatible** on
   Groq; they are implemented as separate request stages and a test asserts
   neither stage sends the other's options.

### 1.4 `.env` problems found (not modified — reporting only)

`backend/.env` was left untouched as instructed, but it contains three issues:

| Issue | Effect | Fix |
|---|---|---|
| `AI_FALLBACK_ENABLED=true` **then** `AI_FALLBACK_ENABLED=false` | The last value wins → **fallback is disabled by default** | delete the `false` line |
| `AI_FALLBACK_PROVIDER=grok` (typo) | Would have failed validation | auto-normalised to `groq` (with a test) |
| `GROK_MODEL=allam-2-7b` (typo key) | Ignored; `GROQ_MODEL` unset | delete it, or rename to `GROQ_MODEL=openai/gpt-oss-120b` |

---

## 2. Implemented files

### New

| File | Purpose |
|---|---|
| `app/services/ai/capabilities.py` | `Capability` enum, per-provider declarations, provider-name normalisation |
| `app/services/ai/groq.py` | `GroqProvider`, `GroqAiService`, `UnavailableGroqService`, `build_groq_service` |
| `app/services/ai/router.py` | `ProviderRouter`, `RouteMetadata`, fallback eligibility rules |
| `app/services/ai/circuit.py` | `CircuitBreaker` (threshold, cooldown, single-flight probe) |
| `app/services/ai/quota_store.py` | SQLite provider/model counters + circuit state |
| `app/services/ai/providers.py` | Builds the provider chain and router |
| `tests/fake_groq.py` | Fake `AsyncGroq` surface |
| `tests/test_groq_provider.py` | 22 tests |
| `tests/test_router.py` | 30 tests |
| `tests/test_provider_integration.py` | 17 tests |

### Modified

`app/config.py`, `app/core/errors.py`, `app/main.py`, `app/api/dependencies.py`,
`app/api/routes/ai.py`, `app/schemas/ai.py`, `app/schemas/grounded.py`,
`app/schemas/structured.py`, `app/services/ai/__init__.py` (lazy exports, breaks an
import cycle), `app/services/ai/schema.py` (strict JSON-schema converter),
`app/services/ai/prompts.py`, `app/services/ai/tools/definitions.py`
(`build_groq_tool_declarations`), `requirements.txt`, `.env.example`,
`.gitignore`, `README.md`, `AGENTS.md`, `docs/ROADMAP.md`.

---

## 3. Provider routing behaviour

```
request ─▶ capability check ─▶ primary (gemini)
                                   │
                     eligible failure? ──no──▶ raise to caller
                                   │yes
                              one retry (transient only)
                                   │
                          one provider switch ─▶ groq
                                   │
                        both fail ─▶ 503 ai_providers_unavailable
```

* **Fallback allowed:** quota/429, transient 5xx, timeout, network error, missing
  primary credentials, local budget exhausted.
* **Never falls back:** `invalid_request`, `ai_schema_violation`,
  `ai_invalid_response`, safety refusals, `ai_cancelled` (cancellation),
  unauthorized/unsupported data requests.
* **Max one switch per user request**, enforced with a `ContextVar` budget; the
  first successful provider is pinned so a tool loop cannot switch twice.
* **Max one retry** per provider for transient failures; 429 is never retried.
* **SDK retries disabled** (`AsyncGroq(max_retries=0)`); the router is the only
  retry authority. Gemini keeps its bounded `AI_MAX_RETRIES`.
* **Context preserved:** a switch rebuilds the conversation from the neutral
  `ToolExchange` contract (tool name + validated args + JSON result). No
  provider-specific tool-call ids or reasoning are passed between providers.
* **No duplicate Geoapify calls:** completed tool results are replayed to the new
  provider. Verified by a test asserting exactly one Geoapify request and by the
  live run (1 credit).
* **Capability-aware:** only providers declaring the needed capability are tried;
  Groq vision (`qwen/qwen3.8-27b`) is declared nowhere yet (P6).

---

## 4. Quotas and circuit breaker

| Control | Value (configurable) |
|---|---|
| Groq requests/day | `GROQ_DAILY_REQUEST_BUDGET=500` |
| Groq tokens/day | `GROQ_DAILY_TOKEN_BUDGET=100000` |
| Counted events | every dispatched request, **every retry**, every tool-loop iteration |
| Circuit threshold | `AI_CIRCUIT_BREAKER_THRESHOLD=3` consecutive transient failures |
| Cooldown | `AI_CIRCUIT_BREAKER_COOLDOWN_SECONDS=300`, extended by `Retry-After` when longer |
| Recovery probe | exactly one in flight; concurrent callers blocked |
| Persistence | SQLite `QUOTA_DB_PATH=backend_quota.sqlite3`, per `(provider, model, UTC day)` |
| Geoapify | unchanged shared 500-credit/day backend ceiling |

Circuit states: healthy → (3 failures) → **open** (blocked for cooldown) →
**half-open** (one probe) → success resets, failure re-opens.

---

## 5. API changes (backward compatible)

`/api/v1/ai/status` now additionally returns:

```json
{
  "providers": {
    "primary": "gemini",
    "fallback": "groq",
    "fallback_enabled": true,
    "providers": {
      "gemini": {"available": true, "model": "gemini-3.8-flash",
                 "circuit": {"open": false, "consecutive_failures": 0},
                 "usage": {"requests": 0, "tokens": 0}},
      "groq":   {"available": true, "model": "openai/gpt-oss-120b",
                 "daily_request_budget": 500, "requests_remaining": 500,
                 "daily_token_budget": 100000, "tokens_remaining": 100000}
    }
  },
  "features": {"provider_fallback": true}
}
```

`/ai/chat`, `/ai/structured` and `/ai/grounded` add `provider` and
`fallback_used`; all previous fields (`text`/`data`, `model`, `usage`,
`finish_reason`, `request_id`, `grounding`, `places`, `route`, `sources`,
`warnings`, `limitations`, `tool_calls`) are unchanged. 179 pre-existing tests
still pass unmodified apart from one status-reason string assertion.

**Disclosure:** `provider` + `fallback_used` make multi-provider processing
explicit per response, and `/ai/status` names both providers. Location sharing
stays opt-in via `context.location` and is still marked user-provided, not
verified.

Android never contacts Gemini or Groq directly; both keys remain backend-only.

---

## 6. Test results

```
248 passed in 17.42s
```

| Module | Tests |
|---|---|
| pre-existing (unchanged behaviour) | 179 |
| `test_groq_provider.py` | 22 |
| `test_router.py` | 30 |
| `test_provider_integration.py` | 17 |

Coverage of the requested cases: Groq text/structured/function calling; Gemini
success without fallback; 429/503/timeout → Groq; both providers unavailable;
circuit recovery + cooldown + single-flight probe; persistent provider-specific
quotas (across store instances); capability-aware routing; context preservation;
no duplicated tool execution; cancellation and caller errors without fallback;
secret redaction; API backward compatibility.

---

## 7. Remaining blockers / limitations

1. **`.env` must be fixed** for fallback to be on by default (§1.4).
2. **Gemini free daily quota is still exhausted.** Live Gemini *success* was not
   re-verified in this phase; only its failure path was (which is exactly what
   fallback exists for). Re-run a Gemini-primary success when the quota resets.
3. Groq vision (`qwen/qwen3.8-27b`) is configured but has no endpoint — P6.
4. Quota counters are per process *and* persisted, but two backend instances
   sharing one SQLite file would need WAL tuning; not a supported setup.
5. Groq `transit` routing mode is Geoapify-only (unrelated to the LLM).
6. Carried P3 debt (current-location place-details crash) is untouched.

---

## 8. Git

Branch `feat/p4-ai-foundation`; nothing committed, pushed or merged.

```text
 M AGENTS.md
 M README.md
 M docs/ROADMAP.md
 M backend/.env.example
 M backend/.gitignore
 M backend/requirements.txt
 M backend/app/config.py
 M backend/app/core/errors.py
 M backend/app/main.py
 M backend/app/api/dependencies.py
 M backend/app/api/routes/ai.py
 M backend/app/schemas/ai.py
 M backend/app/schemas/grounded.py
 M backend/app/schemas/structured.py
 M backend/app/services/ai/__init__.py
 M backend/app/services/ai/prompts.py
 M backend/app/services/ai/schema.py
 M backend/app/services/ai/tools/definitions.py
?? backend/app/services/ai/capabilities.py
?? backend/app/services/ai/circuit.py
?? backend/app/services/ai/groq.py
?? backend/app/services/ai/providers.py
?? backend/app/services/ai/quota_store.py
?? backend/app/services/ai/router.py
?? backend/tests/fake_groq.py
?? backend/tests/test_groq_provider.py
?? backend/tests/test_provider_integration.py
?? backend/tests/test_router.py
?? docs/P4_MULTI_PROVIDER_AI_REPORT.md
```

`backend/.env` is untouched and git-ignored; `*.sqlite3` was added to
`backend/.gitignore`. No credential appears in any tracked file.

---

## 9. Relationship to P4.7–P4.8

This change is the **provider layer only**. It deliberately does not:

* add a Retrofit client or any AI UI in the Android app (P4.7),
* touch the Explore screen or P3 code,
* implement P5 itinerary/guide/quest features.

The Android integration assignment can build on the now-stable contract:
`/ai/grounded` returns `provider`, `fallback_used`, `grounding`, verified places
with provider ids, optional `route`, `sources`, `warnings` and `request_id`. The
client should treat `503 ai_providers_unavailable` as "both providers down" and
fall back to its existing local Geoapify layer.
