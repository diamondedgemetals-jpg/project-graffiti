# E2E Test Infra: Project Graffiti Production Monetization & Platform Upgrade

## Test Philosophy
- Opaque-box, requirement-driven, deterministic verification.
- Covers full lifecycle: credit initialization, tier unlocking, watermark presence/absence, consumable refills, rewarded ad credit grants, BYOK zero-cost synthesis, atomic credit deduction (never on failure), and billing persistence.

## Feature Inventory Mapping
| # | Feature | Requirement | Tier 1 | Tier 2 | Tier 3 |
|---|---------|-------------|:------:|:------:|:------:|
| 1 | Free Tier Defaults & Tool Locking | R1 | 5 | 5 | ✓ |
| 2 | Free Tier Watermarking | R1 | 5 | 5 | ✓ |
| 3 | Lifetime Passes ($9.99 & $19.99) | R1 | 5 | 5 | ✓ |
| 4 | Consumable Refill Packs | R2 | 5 | 5 | ✓ |
| 5 | AdMob Rewarded Ads (+1 Credit) | R2 | 5 | 5 | ✓ |
| 6 | BYOK Gemini API Key Escape Hatch | R2 | 5 | 5 | ✓ |
| 7 | Header Credit Pill & Store Modal | R3 | 5 | 5 | ✓ |
| 8 | Synthesize CTA Layout & Credit Text | R3 | 5 | 5 | ✓ |
| 9 | Atomic Credit Deduction | R3 | 5 | 5 | ✓ |
| 10 | Billing Bridge & Local Persistence | R4 | 5 | 5 | ✓ |
| 11 | Window Security (`FLAG_SECURE`) | R4 | 5 | 5 | ✓ |
| 12 | Export & Sharing Options | R4 | 5 | 5 | ✓ |
| 13 | Play In-App Review & Engage SDKs | R4 | 5 | 5 | ✓ |
| 14 | Adaptive Phone & Tablet UI | R4 | 5 | 5 | ✓ |
| 15 | Legal Docs Compliance | R4 | 5 | 5 | ✓ |

## Test Architecture
- **Runner**: Gradle JUnit & Robolectric (`.\gradlew.bat testDebugUnitTest --no-configuration-cache`).
- **Test Packages**:
  - `app/src/test/java/com/example/ui/SubscriptionAndLimitsTest.kt`
  - `app/src/test/java/com/example/e2e/Tier1FeatureCoverageTest.kt`
  - `app/src/test/java/com/example/e2e/Tier2BoundaryCornerTest.kt`
  - `app/src/test/java/com/example/e2e/Tier3CrossFeatureTest.kt`
  - `app/src/test/java/com/example/e2e/Tier4RealWorldScenarioTest.kt`
  - `app/src/test/java/com/example/ai/NanoBananaServiceTest.kt`
  - `app/src/test/java/com/example/billing/BillingManagerTest.kt`
  - `app/src/test/java/com/example/ads/RewardedAdManagerTest.kt`

## Real-World Application Scenarios (Tier 4)
| # | Scenario | Features Exercised | Complexity |
|---|----------|--------------------|------------|
| 1 | New User Free Onboarding & Synthesis Exhaustion | F1, F2, F7, F8, F9 | Medium |
| 2 | Refill Modal Trigger & 50-Can Consumable Purchase | F4, F7, F9, F10 | Medium |
| 3 | Street King Pass ($9.99) Purchase & Unlocked Tool Flow | F1, F2, F3, F10 | High |
| 4 | All-City Legend ($19.99) with Mixer Presets & BYOK Setup | F3, F6, F8, F9, F10 | High |
| 5 | AdMob Rewarded Ad Watch from Zero Balance & Atomic Deduction | F4, F5, F7, F9 | Medium |
| 6 | Export Artwork to Watermarked PDF vs Pro Clean PDF | F2, F3, F12 | Medium |

## Coverage Thresholds
- Tier 1 (Feature Coverage): >=5 tests per core feature area.
- Tier 2 (Boundary & Corner Cases): 0 credits boundary, overflow credits, malformed BYOK keys, network timeouts, offline billing fallback.
- Tier 3 (Cross-Feature Combinations): Lifetime pass + Consumable refill, BYOK + Refill, AdMob reward during active synthesis.
- Tier 4 (Real-World Scenarios): >=5 complete end-to-end user workflows.
