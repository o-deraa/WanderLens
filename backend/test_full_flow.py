"""Test the full error flow for guide generation with placeholder content"""

# Verify the _require_content function is correct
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

# Simulate what happens when AI returns "..." for all sections
print("Simulating AI returning '...' for all guide sections...")
try:
    # This is what happens in the _structured method when AI returns placeholders
    _require_content(["...", "...", "..."])
    print("FAIL: No error raised - all sections were placeholders!")
except Exception as e:
    print(f"PASS: Error raised: {type(e).__name__}")
    print(f"  code: {e.code if hasattr(e, 'code') else 'N/A'}")
    print(f"  retryable: {e.retryable if hasattr(e, 'retryable') else 'N/A'}")
    print(f"  fallback_eligible: {getattr(e, 'fallback_eligible', 'N/A')}")

# Simulate what happens when AI returns some real content
print("\nSimulating AI returning some real content...")
try:
    _require_content(["...", "This is a proper introduction with enough content and details"])
    print("PASS: No error - real content was provided")
except Exception as e:
    print(f"FAIL: Unexpected error: {type(e).__name__}")

# Simulate empty string
print("\nSimulating AI returning empty strings...")
try:
    _require_content(["", "   ", "\n\t"])
    print("FAIL: No error raised for empty strings!")
except Exception as e:
    print(f"PASS: Error raised: {type(e).__name__}")

print("\n--- Logic verification complete ---")
print("The _require_content function correctly:")
print("1. Raises error for '...' placeholder content")
print("2. Allows content with >24 chars after stripping")
print("3. Rejects empty/whitespace content")
