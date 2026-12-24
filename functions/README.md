# Project Graffiti Backend (Firebase Cloud Functions v2 + Render HTTP API)

Shared TypeScript backend handling Google Play purchase verification, rewarded-ad token grants, atomic spray-can token consumption, and AdMob Server-Side Verification (SSV).

## Entrypoints
- **Firebase Cloud Functions v2**: `src/index.ts` (uses `firebase-functions/params`, deferred `onInit()` SDK initialization, and `cpu: "gcf_gen1"` cost parity).
- **Render Node.js Web Service**: `src/server.ts` (`npm start`, listens on `0.0.0.0:$PORT`, health check at `GET /healthz`).

## Parameterized Configuration (`.env` / Render Environment)

| Variable | Type | Default | Description |
| --- | --- | --- | --- |
| `FIRESTORE_DATABASE_ID` | String | `ai-studio-android-projectg-4694c7ae-ae6b-4558-ad44-d8565b269ea9` | Named Firestore database ID |
| `ANDROID_PACKAGE_NAME` | String | `com.aistudio.graffiti.qpmkrz` | Expected Android package name for Play verification |
| `ADMOB_PUBLISHER_ID` | String | `pub-4285355284769713` | Authorized AdMob publisher ID |
| `MAX_REWARDED_CREDITS_PER_DAY` | Integer | `1` | Daily cap for free rewarded-ad tokens per user (UTC day) |
| `FIREBASE_SERVICE_ACCOUNT_JSON` | Secret (Render only) | *(unset)* | Raw or base64-encoded Firebase service account JSON for Render |
| `GCP_PROJECT_ID` | String | `project-graffiti-c3b6d` | Google Cloud project owning the Pub/Sub topics |
| `PUBSUB_CLOUD_EVENTS_TOPIC` | String | `graffiti-cloud-events` | Pub/Sub topic for billing, token, account, and Blackbook cloud events |
| `PUBSUB_PLAY_RTDN_TOPIC` | String | `graffiti-play-rtdn` | Pub/Sub topic for Google Play Real-Time Developer Notifications (RTDN) |
| `PUBSUB_DLQ_TOPIC` | String | `graffiti-cloud-events-dlq` | Dead-letter topic after 5 failed push delivery attempts |
| `PUBSUB_PUSH_TOKEN` | Secret (optional) | *(unset)* | Shared token verified on `/api/pubsub/events` and `/api/pubsub/play-rtdn` |

## Pub/Sub Endpoints & Topics
- `GET /api/pubsub/status` — reports configured GCP project and Pub/Sub topic names.
- `POST /api/pubsub/publish` — Firebase Bearer-authenticated endpoint to publish structured events to `graffiti-cloud-events`.
- `POST /api/pubsub/events` — push subscription handler (`graffiti-cloud-events-render-sub`) persisting event audits to `cloud_events/{id}`.
- `POST /api/pubsub/play-rtdn` — push subscription handler (`graffiti-play-rtdn-render-sub`) decoding Google Play RTDN notifications.
- Cloud Functions v2 triggers: `onGraffitiCloudEvent` and `onPlayRtdnEvent`.

## Commands

```bash
npm ci --include=dev
npm run build
npm test
```

## Deploy
- **Firebase**: `firebase deploy --only firestore:rules,functions --project project-graffiti-c3b6d` *(Cloud Functions v2 requires Firebase Blaze billing)*
- **Render**: Auto-deploys from `main` via root `render.yaml` Blueprint.
