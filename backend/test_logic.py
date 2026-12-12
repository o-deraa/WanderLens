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

# Test the exact case from the issue
print("Test 1: '...' should trigger error")
try:
    _require_content(["..."])
    print("  FAIL: ... did not trigger error")
except Exception as e:
    print(f"  PASS: ... triggered {type(e).__name__}")

# Test with mixed content (placeholder + real content)
print("\nTest 2: '... Some real content' should NOT trigger error")
try:
    _require_content(["...", "Some real content here"])
    print("  PASS: Mixed content did not trigger error (has real content)")
except Exception as e:
    print(f"  FAIL: Mixed content triggered error: {type(e).__name__}")

# Test with just whitespace
print("\nTest 3: '   ' should trigger error")
try:
    _require_content(["   "])
    print("  FAIL: whitespace did not trigger error")
except Exception as e:
    print(f"  PASS: whitespace triggered {type(e).__name__}")

# Test with enough real content
print("\nTest 4: 'This is a proper introduction with enough content' should NOT trigger error")
try:
    _require_content(["This is a proper introduction with enough content"])
    print("  PASS: Proper content did not trigger error")
except Exception as e:
    print(f"  FAIL: Proper content triggered error: {type(e).__name__}")
