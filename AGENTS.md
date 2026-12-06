# WanderLens contributor instructions
- Preserve namespace/applicationId `com.deradoesstuff.wanderlens`.
- Work phase by phase; do not implement unrequested roadmap stages.
- Keep UI state in ViewModels where needed; use lifecycle-aware state collection.
- Add dependencies only with an actual use case; use the version catalog.
- Keep API credentials on a backend; never embed in the APK.
- Geographic facts and routes must come from actual data providers, not invented LLM output.
- Request device permissions only when needed. Handle denial and missing sensors.
- Do not claim builds/tests passed unless executed. Record commands and actual outcomes.
- P1 placeholders are intentional. Replace them incrementally.
