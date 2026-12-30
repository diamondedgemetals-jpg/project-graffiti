import * as http from "node:http";
import { URL } from "node:url";
import { App, ServiceAccount, applicationDefault, cert, getApp, getApps, initializeApp } from "firebase-admin/app";
import { getAuth } from "firebase-admin/auth";
import { getFirestore } from "firebase-admin/firestore";
import {
  ADMOB_PUBLISHER_ID,
  ANDROID_PACKAGE_NAME,
  FIRESTORE_DATABASE_ID,
  MAX_REWARDED_CREDITS_PER_DAY,
} from "./catalog";
import {
  AdMobSsvVerifier,
  DomainError,
  FirestoreLike,
  HandlerConfig,
  PlayPurchaseVerifier,
  admobSsvCallbackHandler,
  consumeSprayCanTokenHandler,
  recordRewardedAdTokenHandler,
  verifyPlayPurchaseHandler,
} from "./handlers";
import { createGooglePlayVerifier, googleAdMobSsvVerifier } from "./verifiers";
import {
  AiHandlerDeps,
  AiHttpError,
  generateDesignHandler,
  generateGraffitiArtHandler,
  generateStickerHandler,
  suggestTagsHandler,
} from "./ai";
import { Graffiti8kError, Graffiti8kJobManager } from "./graffiti8k";
import {
  GraffitiCloudEvent,
  GraffitiCloudEventType,
  PlayRtdnNotification,
  PubSubPublisher,
  PubSubPushEnvelope,
  createGooglePubSubPublisher,
  decodePubSubJson,
  handlePlayRtdnEvent,
  recordCloudEventAudit,
  resolvePubSubConfig,
  verifyPubSubPushToken,
} from "./pubsub";

const MAX_BODY_BYTES = 64 * 1024;

export interface ServerDeps {
  isConfigured: () => boolean;
  getDb: () => FirestoreLike;
  verifyIdToken: (idToken: string) => Promise<string>;
  playVerifier: PlayPurchaseVerifier;
  admobSsvVerifier: AdMobSsvVerifier;
  pubSubPublisher?: PubSubPublisher;
  aiDeps?: AiHandlerDeps;
  graffiti8kManager?: Graffiti8kJobManager;
  handlerConfig?: HandlerConfig;
}

class HttpStatusError extends Error {
  constructor(
    public readonly statusCode: number,
    message: string
  ) {
    super(message);
  }
}

function parseServiceAccountFromEnv(rawValue: string): ServiceAccount {
  const trimmed = rawValue.trim();
  const jsonString = trimmed.startsWith("{")
    ? trimmed
    : Buffer.from(trimmed, "base64").toString("utf8");
  return JSON.parse(jsonString) as ServiceAccount;
}

export function createFirebaseDeps(): ServerDeps {
  let cachedApp: App | null = null;
  let cachedDb: FirestoreLike | null = null;

  const hasEnvCredentials = (): boolean => {
    const rawJson = process.env.FIREBASE_SERVICE_ACCOUNT_JSON?.trim();
    const gacPath = process.env.GOOGLE_APPLICATION_CREDENTIALS?.trim();
    return Boolean(rawJson || gacPath);
  };

  const getFirebaseApp = (): App => {
    if (cachedApp) return cachedApp;
    if (getApps().length > 0) {
      cachedApp = getApp();
      return cachedApp;
    }
    const rawJson = process.env.FIREBASE_SERVICE_ACCOUNT_JSON?.trim();
    if (rawJson) {
      const serviceAccount = parseServiceAccountFromEnv(rawJson);
      cachedApp = initializeApp({ credential: cert(serviceAccount) });
      return cachedApp;
    }
    if (process.env.GOOGLE_APPLICATION_CREDENTIALS?.trim()) {
      cachedApp = initializeApp({ credential: applicationDefault() });
      return cachedApp;
    }
    throw new HttpStatusError(
      503,
      "Firebase Admin credentials are not configured. Set FIREBASE_SERVICE_ACCOUNT_JSON or GOOGLE_APPLICATION_CREDENTIALS."
    );
  };

  const getDb = (): FirestoreLike => {
    if (cachedDb) return cachedDb;
    const app = getFirebaseApp();
    const databaseId = process.env.FIRESTORE_DATABASE_ID?.trim() || FIRESTORE_DATABASE_ID;
    cachedDb = getFirestore(app, databaseId) as unknown as FirestoreLike;
    return cachedDb;
  };

  const verifyIdToken = async (idToken: string): Promise<string> => {
    const app = getFirebaseApp();
    try {
      const decoded = await getAuth(app).verifyIdToken(idToken);
      if (!decoded.uid) {
        throw new HttpStatusError(401, "Invalid Firebase ID token.");
      }
      return decoded.uid;
    } catch (err) {
      if (err instanceof HttpStatusError) throw err;
      throw new HttpStatusError(401, "Invalid or expired Firebase ID token.");
    }
  };

  const parsedMaxRewarded = Number(process.env.MAX_REWARDED_CREDITS_PER_DAY);
  const handlerConfig: HandlerConfig = {
    androidPackageName: process.env.ANDROID_PACKAGE_NAME?.trim() || ANDROID_PACKAGE_NAME,
    admobPublisherId: process.env.ADMOB_PUBLISHER_ID?.trim() || ADMOB_PUBLISHER_ID,
    maxRewardedCreditsPerDay:
      Number.isFinite(parsedMaxRewarded) && parsedMaxRewarded > 0
        ? Math.floor(parsedMaxRewarded)
        : MAX_REWARDED_CREDITS_PER_DAY,
  };

  return {
    isConfigured: hasEnvCredentials,
    getDb,
    verifyIdToken,
    playVerifier: createGooglePlayVerifier(getFirebaseApp),
    admobSsvVerifier: googleAdMobSsvVerifier,
    pubSubPublisher: createGooglePubSubPublisher(getFirebaseApp, resolvePubSubConfig()),
    handlerConfig,
  };
}

function sendJson(res: http.ServerResponse, statusCode: number, body: unknown): void {
  const payload = JSON.stringify(body);
  res.writeHead(statusCode, {
    "Content-Type": "application/json; charset=utf-8",
    "Content-Length": Buffer.byteLength(payload),
    "X-Content-Type-Options": "nosniff",
  });
  res.end(payload);
}

function readJsonBody(req: http.IncomingMessage): Promise<Record<string, unknown>> {
  return new Promise((resolve, reject) => {
    const chunks: Buffer[] = [];
    let totalBytes = 0;
    req.on("data", (chunk: Buffer) => {
      totalBytes += chunk.length;
      if (totalBytes > MAX_BODY_BYTES) {
        reject(new HttpStatusError(413, "Request body too large."));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on("end", () => {
      if (chunks.length === 0) {
        resolve({});
        return;
      }
      const raw = Buffer.concat(chunks).toString("utf8").trim();
      if (!raw) {
        resolve({});
        return;
      }
      try {
        const parsed = JSON.parse(raw);
        if (parsed && typeof parsed === "object" && !Array.isArray(parsed)) {
          resolve(parsed as Record<string, unknown>);
        } else {
          reject(new HttpStatusError(400, "JSON body must be an object."));
        }
      } catch {
        reject(new HttpStatusError(400, "Invalid JSON body."));
      }
    });
    req.on("error", (err) => reject(err));
  });
}

function extractBearerToken(req: http.IncomingMessage): string {
  const header = req.headers.authorization;
  if (!header) {
    throw new HttpStatusError(401, "Missing Authorization Bearer token.");
  }
  const match = /^Bearer\s+(.+)$/i.exec(header.trim());
  if (!match || !match[1].trim()) {
    throw new HttpStatusError(401, "Invalid Authorization header format.");
  }
  return match[1].trim();
}

function mapError(err: unknown): { statusCode: number; code: string; message: string } {
  if (err instanceof Graffiti8kError) {
    return { statusCode: err.statusCode, code: err.code, message: err.message };
  }
  if (err instanceof AiHttpError) {
    return { statusCode: err.statusCode, code: err.code, message: err.message };
  }
  if (err instanceof HttpStatusError) {
    return { statusCode: err.statusCode, code: `http-${err.statusCode}`, message: err.message };
  }
  if (err instanceof DomainError) {
    const statusMap: Record<DomainError["code"], number> = {
      "invalid-argument": 400,
      unauthenticated: 401,
      "permission-denied": 403,
      "failed-precondition": 409,
    };
    return { statusCode: statusMap[err.code], code: err.code, message: err.message };
  }
  return {
    statusCode: 500,
    code: "internal",
    message: err instanceof Error ? err.message : "Internal server error",
  };
}

export function createAppServer(deps: ServerDeps = createFirebaseDeps()): http.Server {
  const graffiti8k = deps.graffiti8kManager ?? new Graffiti8kJobManager();

  return http.createServer(async (req, res) => {
    try {
      const method = (req.method ?? "GET").toUpperCase();
      const url = new URL(req.url ?? "/", `http://${req.headers.host ?? "localhost"}`);
      const pathname = url.pathname;

      if (pathname.startsWith("/api/generate-graffiti")) {
        const corsOrigin = process.env.GRAFFITI_8K_CORS_ORIGIN?.trim() || "*";
        res.setHeader("Access-Control-Allow-Origin", corsOrigin);
        res.setHeader("Access-Control-Allow-Methods", "GET,POST,OPTIONS");
        res.setHeader("Access-Control-Allow-Headers", "Content-Type,Authorization");
        if (method === "OPTIONS") {
          res.writeHead(204);
          res.end();
          return;
        }
      }

      if (method === "POST" && pathname === "/api/generate-graffiti") {
        if (process.env.GRAFFITI_8K_REQUIRE_AUTH !== "false") {
          const token = extractBearerToken(req);
          await deps.verifyIdToken(token);
        }
        const body = await readJsonBody(req);
        const job = graffiti8k.startJob(body);
        sendJson(res, 202, {
          ...job,
          pollUrl: `/api/generate-graffiti/${encodeURIComponent(job.jobId)}`,
        });
        return;
      }

      if (method === "POST" && pathname === "/api/generate-graffiti/webhooks/magnific") {
        const body = await readJsonBody(req);
        const outcome = graffiti8k.receiveMagnificWebhook(body);
        sendJson(res, 200, { ok: true, ...outcome });
        return;
      }

      const downloadMatch = /^\/api\/generate-graffiti\/([^/]+)\/download$/.exec(pathname);
      if (method === "GET" && downloadMatch) {
        if (process.env.GRAFFITI_8K_REQUIRE_AUTH !== "false") {
          const token = extractBearerToken(req);
          await deps.verifyIdToken(token);
        }
        const jobId = decodeURIComponent(downloadMatch[1]);
        const file = await graffiti8k.getDownloadableImage(jobId);
        res.writeHead(200, {
          "Content-Type": file.mimeType,
          "Content-Length": file.buffer.byteLength,
          "Content-Disposition": `attachment; filename="${file.filename}"`,
          "Cache-Control": "private, max-age=3600",
        });
        res.end(file.buffer);
        return;
      }

      const statusMatch = /^\/api\/generate-graffiti\/([^/]+)$/.exec(pathname);
      if (method === "GET" && statusMatch) {
        if (process.env.GRAFFITI_8K_REQUIRE_AUTH !== "false") {
          const token = extractBearerToken(req);
          await deps.verifyIdToken(token);
        }
        const jobId = decodeURIComponent(statusMatch[1]);
        const job = graffiti8k.getJob(jobId);
        sendJson(res, 200, job);
        return;
      }

      if (method === "GET" && (pathname === "/healthz" || pathname === "/")) {
        const pubSubCfg = deps.pubSubPublisher?.getConfig() ?? resolvePubSubConfig();
        sendJson(res, 200, {
          ok: true,
          service: "project-graffiti-api",
          firestoreConfigured: deps.isConfigured(),
          pubsubConfigured: Boolean(deps.pubSubPublisher),
          pubsubTopic: pubSubCfg.cloudEventsTopic,
          aiConfigured: Boolean(deps.aiDeps?.apiKey?.trim() || process.env.GEMINI_API_KEY?.trim()),
          magnificConfigured: Boolean(
            deps.aiDeps?.magnificApiKey?.trim() ||
            process.env.MAGNIFIC_API_KEY?.trim() ||
            process.env.FREEPIK_API_KEY?.trim()
          ),
        });
        return;
      }

      if (method === "POST" && pathname === "/api/ai/sticker") {
        const token = extractBearerToken(req);
        await deps.verifyIdToken(token);
        const body = await readJsonBody(req);
        const result = await generateStickerHandler(body, deps.aiDeps);
        sendJson(res, 200, result);
        return;
      }

      if (method === "POST" && pathname === "/api/ai/graffiti-art") {
        const token = extractBearerToken(req);
        await deps.verifyIdToken(token);
        const body = await readJsonBody(req);
        const result = await generateGraffitiArtHandler(body, deps.aiDeps);
        sendJson(res, 200, result);
        return;
      }

      if (method === "POST" && pathname === "/api/ai/design") {
        const token = extractBearerToken(req);
        await deps.verifyIdToken(token);
        const body = await readJsonBody(req);
        const result = await generateDesignHandler(body, deps.aiDeps);
        sendJson(res, 200, result);
        return;
      }

      if (method === "POST" && pathname === "/api/ai/tags") {
        const token = extractBearerToken(req);
        await deps.verifyIdToken(token);
        const body = await readJsonBody(req);
        const result = await suggestTagsHandler(body, deps.aiDeps);
        sendJson(res, 200, result);
        return;
      }

      if (method === "GET" && pathname === "/api/pubsub/status") {
        const cfg = deps.pubSubPublisher?.getConfig() ?? resolvePubSubConfig();
        sendJson(res, 200, {
          ok: true,
          projectId: cfg.projectId,
          cloudEventsTopic: cfg.cloudEventsTopic,
          playRtdnTopic: cfg.playRtdnTopic,
          dlqTopic: cfg.dlqTopic,
          publisherEnabled: Boolean(deps.pubSubPublisher),
          pushTokenRequired: Boolean(cfg.pushToken),
        });
        return;
      }

      if (method === "POST" && pathname === "/api/pubsub/publish") {
        const token = extractBearerToken(req);
        const uid = await deps.verifyIdToken(token);
        const body = await readJsonBody(req);
        const eventType = (typeof body.eventType === "string" ? body.eventType : "CLOUD_SERVER_PING") as GraffitiCloudEventType;
        const allowedEvents = new Set<GraffitiCloudEventType>([
          "PLAY_PURCHASE_VERIFIED",
          "REWARDED_AD_TOKEN_GRANTED",
          "SPRAY_CAN_TOKEN_CONSUMED",
          "BLACKBOOK_SYNCED",
          "USER_ACCOUNT_UPDATED",
          "CLOUD_SERVER_PING",
        ]);
        if (!allowedEvents.has(eventType)) {
          throw new HttpStatusError(400, `Unsupported eventType '${eventType}'.`);
        }
        const event: GraffitiCloudEvent = {
          eventType,
          uid,
          eventId: typeof body.eventId === "string" ? body.eventId : undefined,
          source: "render-api",
          payload: body.payload && typeof body.payload === "object" && !Array.isArray(body.payload)
            ? (body.payload as Record<string, unknown>)
            : {},
          timestamp: Date.now(),
        };
        if (!deps.pubSubPublisher) {
          throw new HttpStatusError(503, "Pub/Sub publisher is not configured.");
        }
        const publishResult = await deps.pubSubPublisher.publish(event);
        sendJson(res, publishResult.published ? 200 : 502, {
          ok: publishResult.published,
          ...publishResult,
        });
        return;
      }

      if (method === "POST" && pathname === "/api/pubsub/events") {
        const cfg = deps.pubSubPublisher?.getConfig() ?? resolvePubSubConfig();
        const queryToken = url.searchParams.get("token") ?? undefined;
        if (!verifyPubSubPushToken(cfg.pushToken, req.headers.authorization, queryToken)) {
          throw new HttpStatusError(403, "Invalid Pub/Sub push token.");
        }
        const envelope = (await readJsonBody(req)) as unknown as PubSubPushEnvelope;
        const decoded = decodePubSubJson<Record<string, unknown>>(envelope);
        if (!decoded.ok) {
          throw new HttpStatusError(400, decoded.error);
        }
        if (deps.isConfigured()) {
          await recordCloudEventAudit(deps.getDb(), `evt_${decoded.messageId}`, {
            subscription: decoded.subscription,
            attributes: decoded.attributes,
            data: decoded.data,
            messageId: decoded.messageId,
          });
        }
        sendJson(res, 200, { ok: true, messageId: decoded.messageId });
        return;
      }

      if (method === "POST" && pathname === "/api/pubsub/play-rtdn") {
        const cfg = deps.pubSubPublisher?.getConfig() ?? resolvePubSubConfig();
        const queryToken = url.searchParams.get("token") ?? undefined;
        if (!verifyPubSubPushToken(cfg.pushToken, req.headers.authorization, queryToken)) {
          throw new HttpStatusError(403, "Invalid Pub/Sub push token.");
        }
        const envelope = (await readJsonBody(req)) as unknown as PubSubPushEnvelope;
        const decoded = decodePubSubJson<PlayRtdnNotification>(envelope);
        if (!decoded.ok) {
          throw new HttpStatusError(400, decoded.error);
        }
        if (deps.isConfigured()) {
          const outcome = await handlePlayRtdnEvent(deps.getDb(), decoded.data, decoded.messageId);
          sendJson(res, 200, { ok: true, messageId: decoded.messageId, ...outcome });
        } else {
          sendJson(res, 200, { ok: true, messageId: decoded.messageId, persisted: false });
        }
        return;
      }

      if (method === "GET" && pathname === "/api/admob-ssv") {
        const db = deps.getDb();
        const queryParams: Record<string, string | undefined> = {};
        for (const [k, v] of url.searchParams.entries()) {
          queryParams[k] = v;
        }
        const outcome = await admobSsvCallbackHandler(
          db,
          deps.admobSsvVerifier,
          queryParams,
          Date.now(),
          deps.handlerConfig
        );
        sendJson(res, outcome.status, { ok: outcome.ok, message: outcome.message });
        return;
      }

      if (method === "POST" && pathname === "/api/verify-play-purchase") {
        const token = extractBearerToken(req);
        const uid = await deps.verifyIdToken(token);
        const body = await readJsonBody(req);
        const result = await verifyPlayPurchaseHandler(
          deps.getDb(),
          deps.playVerifier,
          uid,
          body,
          Date.now(),
          deps.handlerConfig
        );
        if (!result.alreadyProcessed && deps.pubSubPublisher) {
          deps.pubSubPublisher
            .publish({
              eventType: "PLAY_PURCHASE_VERIFIED",
              uid,
              eventId: result.eventId,
              source: "render-api",
              payload: { skuId: body.skuId, tier: result.wallet.tier, aiCredits: result.wallet.aiCredits },
              timestamp: Date.now(),
            })
            .catch((e) => console.warn("Pub/Sub purchase publish skipped:", e));
        }
        sendJson(res, 200, result);
        return;
      }

      if (method === "POST" && pathname === "/api/record-rewarded-ad-token") {
        const token = extractBearerToken(req);
        const uid = await deps.verifyIdToken(token);
        const body = await readJsonBody(req);
        const result = await recordRewardedAdTokenHandler(
          deps.getDb(),
          uid,
          body,
          Date.now(),
          deps.handlerConfig
        );
        if (!result.alreadyProcessed && deps.pubSubPublisher) {
          deps.pubSubPublisher
            .publish({
              eventType: "REWARDED_AD_TOKEN_GRANTED",
              uid,
              eventId: result.eventId,
              source: "render-api",
              payload: { freeTokens: result.wallet.freeTokens, aiCredits: result.wallet.aiCredits },
              timestamp: Date.now(),
            })
            .catch((e) => console.warn("Pub/Sub rewarded publish skipped:", e));
        }
        sendJson(res, 200, result);
        return;
      }

      if (method === "POST" && pathname === "/api/consume-spray-can-token") {
        const token = extractBearerToken(req);
        const uid = await deps.verifyIdToken(token);
        const body = await readJsonBody(req);
        const result = await consumeSprayCanTokenHandler(
          deps.getDb(),
          uid,
          body,
          Date.now(),
          deps.handlerConfig
        );
        if (!result.alreadyProcessed && deps.pubSubPublisher) {
          deps.pubSubPublisher
            .publish({
              eventType: "SPRAY_CAN_TOKEN_CONSUMED",
              uid,
              eventId: result.eventId,
              source: "render-api",
              payload: { tokenKind: result.tokenKind, aiCredits: result.wallet.aiCredits },
              timestamp: Date.now(),
            })
            .catch((e) => console.warn("Pub/Sub consume publish skipped:", e));
        }
        sendJson(res, 200, result);
        return;
      }

      sendJson(res, 404, { ok: false, error: "Not found" });
    } catch (err) {
      const mapped = mapError(err);
      sendJson(res, mapped.statusCode, { ok: false, code: mapped.code, error: mapped.message });
    }
  });
}

if (require.main === module) {
  const port = Number(process.env.PORT || 10000);
  const host = "0.0.0.0";
  const server = createAppServer();

  server.listen(port, host, () => {
    console.log(`project-graffiti-api listening on http://${host}:${port}`);
  });

  const shutdown = (signal: string) => {
    console.log(`Received ${signal}, shutting down gracefully...`);
    server.close(() => {
      process.exit(0);
    });
    setTimeout(() => process.exit(1), 10_000).unref();
  };

  process.on("SIGTERM", () => shutdown("SIGTERM"));
  process.on("SIGINT", () => shutdown("SIGINT"));
}
