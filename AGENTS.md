# WanderLens contributor instructions
- Preserve namespace/applicationId `com.deradoesstuff.wanderlens`.
- Work phase by phase; do not implement unrequested roadmap stages.
- Keep UI state in ViewModels where needed; use lifecycle-aware state collection.
- Add dependencies only with an actual use case; use the version catalog.
- Keep API credentials on a backend; never embed in the APK.
- Geographic facts and routes must come from actual data providers, not invented LLM output.
- Request device permissions only when needed. Handle denial and missing sensors.
- Do not claim builds/tests passed unless executed. Record commands and actual outcomes.
- Mandatory Zero-Cost API Policy: All WanderLens services (geospatial, AI, backend) must support full development and demonstration at Rp0 (no paid subscriptions, no credit cards required, no trial-only tiers, no auto-overages).
- P1 placeholders are intentional. Replace them incrementally.

## Mandatory Development Workflow

### Agent Responsibilities
- Implement all approved feature requirements completely.
- Resolve compilation errors and confirmed implementation defects.
- Write meaningful unit and integration tests.
- Run build, unit tests, and lint until successful.
- Fix newly introduced actionable warnings without suppressing diagnostics.
- Maintain documentation and architectural consistency.
- Provide concise implementation reports and manual testing instructions.

### User Responsibilities
- Run the application on a physical Android device.
- Perform manual functional, runtime, and UI/UX testing.
- Report defects and approve completed features.

### Definition of Done
Agent implementation is ready for user testing when:
- All approved functionality is implemented.
- Debug APK builds successfully.
- All automated tests pass.
- Lint reports zero errors.
- No known blocking implementation defects remain.
- Remaining warnings and limitations are documented.

Do not claim runtime acceptance without user confirmation or actual evidence.
Do not spend excessive time on ADB interaction, emulator configuration, screenshot collection, or manual device testing. The user handles physical-device testing and acceptance.
