# Simple test of the _require_content logic
def _require_content(blocks):
    """Refuse a structurally valid but content-free answer."""
    text = " ".join(block for block in blocks if block).strip()
    if len(text.strip(".… \u2026 ")) < 24:
        from app.core.errors import ApiError, ErrorCode
        raise ApiError(
            503,
            ErrorCode.AI_PROVIDER_ERROR,
            "The guide could not be generated. No guide content was fabricated.",
            retryable=True,
            fallback_eligible=True,
        )

# Test 1: "..." should trigger the error
try:
    _require_content(["..."])
    print("FAIL: '...' did not trigger error")
except Exception as e:
    print(f"PASS: '...' triggered error: {type(e).__name__}")

# Test 2: Empty string should trigger the error
try:
    _require_content([""])
    print("FAIL: '' did not trigger error")
except Exception as e:
    print(f"PASS: '' triggered error: {type(e).__name__}")

# Test 3: Enough content should NOT trigger error
try:
    _require_content(["This is a proper introduction with enough content"])
    print("PASS: Proper content did not trigger error")
except Exception as e:
    print(f"FAIL: Proper content triggered error: {type(e).__name__}: {e}")

# Test 4: Short content (<24 chars) should trigger error
try:
    _require_content(["Short"])
    print("FAIL: 'Short' did not trigger error")
except Exception as e:
    print(f"PASS: 'Short' triggered error: {type(e).__name__}")

# Test 5: " " (single space) should trigger the error
try:
    _require_content([" "])
    print("FAIL: ' ' did not trigger error")
except Exception as e:
    print(f"PASS: ' ' triggered error: {type(e).__name__}")

# Test 6: "..." with surrounding text should work if enough content
try:
    _require_content(["...", "This is real content"])
    print("PASS: '... This is real content' did not trigger error")
except Exception as e:
    print(f"FAIL: '... This is real content' triggered error: {type(e).__name__}")
