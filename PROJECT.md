# Project: Project Graffiti Production Monetization & Platform Upgrade

## Architecture
- **Platform**: Android SDK 36 (`minSdk = 24`, `targetSdk = 36`, `compileSdk = 36`), Kotlin 2.2.10, Jetpack Compose (`composeBom = 2024.09.00`), AGP 9.1.1.
- **Pattern**: Jetpack Compose + MVVM (`GraffitiViewModel`) + Room (`GraffitiDatabase`) + SharedPreferences local wallet persistence (`MonetizationStore`).
- **Monetization Engine**:
  - `MonetizationStore.kt`: Tier modeling (`FREE`, `STREET_KING_999`, `ALL_CITY_LEGEND_1999`), SKU mapping, credit accounting, BYOK configuration, and watermark rule enforcement.
  - `GraffitiBillingManager.kt`: Dual-layer billing bridge combining Google Play Billing Library + RevenueCat SDK with safe local fallback.
  - `RewardedAdManager.kt`: Google Mobile Ads AdMob rewarded ads manager awarding +1 credit on ad completion.
- **AI Synthesis Pipeline**:
  - `GeminiGraffitiService.kt` & `GeminiCharacterStickerService.kt`: Gemini AI design generation, tag suggestions, and custom character sticker synthesis (`gemini-3.5-flash-lite` / `gemini-3.1-flash-image`) via Firebase AI Logic (with App Check) or BYOK REST API.
  - Atomic credit deduction executed strictly upon valid AI result arrival.
- **Platform & Security**:
  - `MainActivity.kt`: `FLAG_SECURE` window security toggle and enforcement.
  - `ExportDialog.kt` & `GraffitiRenderer.kt`: Transparent sticker export, print poster, Android share sheet, and watermark strip on Free tier.
  - `InAppReviewHelper.kt`: Google Play In-App Review SDK integration.
  - `EngagePublisher.kt`: Google Play Engage SDK integration.
  - Adaptive screen layouts across phone and tablet dimensions.

---

## Feature Inventory
| # | Feature | Description | Milestone | Source |
|---|---------|-------------|-----------|--------|
| 1 | Free Tier Defaults & Tool Locking | Default 3 credits, locked premium caps, stencils, and mascots | M1 | R1 |
| 2 | Free Tier Watermarking | Bottom watermark strip on image save and PDF poster | M1 | R1 |
| 3 | Lifetime Passes ($9.99 & $19.99) | `lifetime_street_king_999` (+75 credits) & `lifetime_all_city_legend_1999` (+220 credits, blueprint presets, concept walls) | M1 | R1 |
| 4 | Consumable Refill Packs | 50 credits ($2.99) and 180 credits ($6.99) refill SKUs + upgrade option | M1 | R2 |
| 5 | AdMob Rewarded Ads | Watch rewarded ad to receive +1 AI credit with test IDs & config | M1 | R2 |
| 6 | BYOK Gemini Key Escape Hatch | Lifetime pass holders can input personal `GEMINI_API_KEY` for unlimited free generations | M1 | R2 |
| 7 | Header Credit Pill & Store Modal | Top bar clickable counter (`🎨 PAID • 3 AI` / `👑 PRO • 220 AI`) opening store dialog | M1 | R3 |
| 8 | Synthesize CTA Layout & Text Fix | Fixed height and text sizing to prevent clipping, dynamic credit cost | M1 | R3 |
| 9 | Atomic Credit Deduction | Strict deduction of 1 credit only upon valid image receipt; never on error | M1 | R3 |
| 10 | Billing Bridge & Persistence | Google Play Billing + RevenueCat + safe local SharedPreferences fallback | M2 | R4 |
| 11 | Window Security (`FLAG_SECURE`) | Configurable `FLAG_SECURE` window protection | M2 | R4 |
| 12 | Export & Sharing Options | Sticker export, print poster, and Android Share Sheet integration | M2 | R4 |
| 13 | Play In-App Review & Engage SDKs | Hook up `com.google.android.play:review` and Google Play Engage SDK | M2 | R4 |
| 14 | Adaptive Phone & Tablet UI | Responsive Compose UI layout adapting to wide screens and tablets without clipping | M2 | R4 |
| 15 | Legal Docs Compliance | Terms of Service and Privacy Policy reflecting monetization, credits, and ads | M2 | R4 |
| 16 | Automated Verification Test Suite | Programmatic unit and Robolectric tests for billing, credits, atomic deduction, and tier gates | M3 | R5 |
| 17 | Play Store Release Package Delivery | `:app:bundleRelease` & `:app:assembleRelease` with `versionCode = 10924`, `versionName = "3.18.0"`, signed with upload keystore, archived to `release-10924/` and `c:\Users\Sarah Houle\Downloads\` | M3 | User instruction |

---

## Milestones
| # | Name | Scope | Dependencies | Status |
|---|------|-------|-------------|--------|
| M1 | Monetization Engine, Lifetime Passes, Credits & UI (R1, R2, R3) | R1: Hybrid Lifetime passes & credits; R2: Refills, AdMob & BYOK; R3: UI credit pill, CTA fixes, atomic deduction, compilation fixes | none | DONE |
| M2 | Billing Bridge, Platform Features & SDKs (R4) | R4: Google Play Billing + RevenueCat fallback, `FLAG_SECURE`, sticker/print/share, In-App Review dependency, Engage SDK, Adaptive layout, Legal docs | M1 | IN_PROGRESS |
| M3 | Comprehensive E2E Verification, Adversarial Hardening & Release Bundle Delivery (R5 + Bundle) | R5: Full automated test suite (Tiers 1-4) + Tier 5 coverage audit + `:app:bundleRelease` / `:app:assembleRelease` signed package delivery (v10924 / 3.18.0) | M1, M2 | PLANNED |

---

## Interface Contracts

### MonetizationStore ↔ GraffitiViewModel
- `UserWalletState(subscriptionTier, isProSubscribed, aiCredits, totalGenerationsUsed, customGeminiKey, purchasedSkus)`
- `fun canGenerateAi(wallet: UserWalletState): Boolean`
- `fun canUseByok(wallet: UserWalletState): Boolean`
- `fun deductOneAiCredit(wallet: UserWalletState): UserWalletState`
- `fun addAiCredits(wallet: UserWalletState, amount: Int): UserWalletState`
- `fun applyPurchaseEntitlement(wallet: UserWalletState, sku: String): UserWalletState`

### GeminiCharacterStickerService ↔ GraffitiViewModel
- `suspend fun generateCharacterSticker(characterPrompt: String, onSprayCan: Boolean = true, customApiKey: String? = null): Result<Bitmap>`
- Contract: Result strictly returns `Result.success(Bitmap)` on valid image or `Result.failure(AiServiceException)` on error; deduction occurs only after successful receipt.

### RewardedAdManager ↔ UI
- `fun loadRewardedAd(activity: Activity)`
- `fun showRewardedAd(activity: Activity, onRewardEarned: (Int) -> Unit, onAdDismissed: () -> Unit)`

---

## Code Layout
- `app/build.gradle.kts`: Dependencies (`play.review`, `purchases`, `play-services-ads`, `engage-core`), SDK configurations, secrets.
- `app/src/main/java/com/example/model/MonetizationStore.kt`: Tier models, wallet state, SKU definitions, entitlement logic.
- `app/src/main/java/com/example/ads/RewardedAdManager.kt`: AdMob rewarded ads loading and reward callbacks.
- `app/src/main/java/com/example/billing/GraffitiBillingManager.kt`: RevenueCat and Play Store billing bridge with local fallback.
- `app/src/main/java/com/example/ai/GeminiAiSupport.kt`: Shared AI error constants, `AiServiceException`, and Firebase error/retry classification helpers.
- `app/src/main/java/com/example/ai/GeminiCharacterStickerService.kt`: Custom character sticker synthesis (`gemini-3.1-flash-image`, `gemini-3.1-flash-image-preview`, `gemini-3.1-flash-lite-image`, `gemini-2.5-flash-image`), BYOK key injection, and background knockout.
- `app/src/main/java/com/example/ui/GraffitiViewModel.kt`: Atomic credit deduction, wallet state flow, tier gating, export watermarking.
- `app/src/main/java/com/example/ui/GraffitiScreen.kt`: Header credit pill, navigation, dialog state.
- `app/src/main/java/com/example/ui/components/GeminiGraffitiAiCard.kt`: Gemini AI Designer, tag suggestions, and custom character sticker controls.
- `app/src/main/java/com/example/ui/components/ProSubscriptionDialog.kt`: Pro store dialog, refill pack UI, alignment fix.
- `app/src/main/java/com/example/ui/components/ExportDialog.kt`: Sticker export, print, share, save HD.
- `app/src/main/java/com/example/ui/components/LegalDocsDialog.kt`: Updated Terms of Service & Privacy Policy.
- `app/src/main/java/com/example/engine/GraffitiRenderer.kt`: Canvas watermarking (`CREATED WITH PROJECT GRAFFITI • GOOGLE PLAY`) and PDF export.
- `app/src/main/java/com/example/review/InAppReviewHelper.kt`: Google Play In-App Review manager.
- `app/src/test/java/com/example/`: Programmatic verification tests.
