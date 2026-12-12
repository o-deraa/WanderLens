# _require_content Implementation Summary

## Problem
When generating a tour guide, the AI sometimes returns placeholder content like `"..."` or empty strings that technically satisfy the JSON schema but result in blank guide sections being displayed to the user.

## Solution
The `_require_content` function was already implemented in `guide.py` to detect and reject content-free AI responses.

## Implementation Details

### Function: `_require_content(blocks: list[str]) -> None`
**Location:** `C:/Users/dewan/AndroidStudioProjects/WanderLens/backend/app/services/ai/guide.py`, line 206

**Logic:**
1. Join all content blocks together
2. Strip leading/trailing whitespace and placeholder punctuation (`.…\u2026`)
3. If remaining text is less than 24 characters, raise a retryable error

**Error raised:**
```python
raise ApiError(
    503,
    ErrorCode.AI_PROVIDER_ERROR,
    _STRUCTURED_FAILURE,
    retryable=True,
    fallback_eligible=True,
)
```

### Call Sites

1. **`generate()` method (line 95):**
   ```python
   _require_content(
       [guide.introduction, guide.history_and_culture]
       + [section.text for section in guide.narration]
   )
   ```
   Validates: introduction, history_and_culture, and all narration sections

2. **`follow_up()` method (line 157):**
   ```python
   _require_content([answer.answer])
   ```
   Validates: the answer content

## Error Flow

1. AI returns placeholder content like `"..."`
2. `_require_content` detects it and raises `ApiError(503, ..., retryable=True, fallback_eligible=True)`
3. Provider router considers this eligible for retry/switch (one switch budget)
4. Android client (`TourGuideScreen.kt`) checks `error.isRetryable` and shows "Retry" button
5. User can retry, which generates a new guide

## Verification

The error type and flags are correct:
- **Status code:** 503
- **Error code:** `ai_provider_error`
- **retryable:** `True` - allows router to retry
- **fallback_eligible:** `True` - allows provider switch

This prevents the app from displaying empty/blank guide sections and provides a better user experience by allowing retries instead of showing broken UI.
