const { onValueCreated } = require("firebase-functions/v2/database");
const { onRequest } = require("firebase-functions/v2/https");
const { defineSecret } = require("firebase-functions/params");
const { initializeApp } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const { getDatabase } = require("firebase-admin/database");
const { getMessaging } = require("firebase-admin/messaging");

initializeApp();

const geminiApiKeySecret = defineSecret("GEMINI_API_KEY");
const DEFAULT_GEMINI_MODEL = "gemini-2.5-flash-lite";
const ALLOWED_GEMINI_MODELS = new Set([
  "gemini-2.5-flash-lite",
  "gemini-2.5-flash",
]);
const DEFAULT_MONTHLY_AI_LIMIT = 300;

function normalizeAlias(raw) {
  if (!raw || typeof raw !== "string") return "";
  return raw
    .trim()
    .split("@")[0]
    .trim()
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .toLowerCase();
}

function isAssignedToAll(assignedTo) {
  const norm = normalizeAlias(assignedTo);
  return norm === "todos" || norm === "all" || norm === "familia" || norm === "everyone";
}

function currentMonthKeyUtc() {
  const now = new Date();
  return `${now.getUTCFullYear()}-${String(now.getUTCMonth() + 1).padStart(2, "0")}`;
}

async function verifyBearerToken(req, res) {
  const authHeader = (req.headers.authorization || "").toString();
  if (!authHeader.startsWith("Bearer ")) {
    res.status(401).json({ error: "Missing Firebase ID token" });
    return null;
  }
  const idToken = authHeader.substring("Bearer ".length).trim();
  try {
    return await getAuth().verifyIdToken(idToken, true);
  } catch (_err) {
    res.status(401).json({ error: "Invalid or expired Firebase ID token" });
    return null;
  }
}

exports.geminiGenerate = onRequest(
  { secrets: [geminiApiKeySecret], timeoutSeconds: 30, cors: false },
  async (req, res) => {
    if (req.method !== "POST") {
      res.status(405).json({ error: "Method not allowed" });
      return;
    }

    const decoded = await verifyBearerToken(req, res);
    if (!decoded) return;

    const uid = decoded.uid;
    const monthKey = currentMonthKeyUtc();
    const db = getDatabase();

    let monthlyLimit = DEFAULT_MONTHLY_AI_LIMIT;
    try {
      const limitSnap = await db.ref("/config/ai_monthly_limit_free").get();
      if (limitSnap.exists()) {
        const parsedLimit = Number(limitSnap.val());
        if (Number.isFinite(parsedLimit) && parsedLimit > 0) {
          monthlyLimit = Math.floor(parsedLimit);
        }
      }
    } catch (_e) {}

    const quotaRef = db.ref(`/usage_quotas/${monthKey}/${uid}/gemini_calls`);
    let quotaAllowed = true;
    try {
      const txRes = await quotaRef.transaction((currentVal) => {
        const currentCount = typeof currentVal === "number" ? currentVal : 0;
        if (currentCount >= monthlyLimit) {
          return undefined; // Abort transaction when quota reached
        }
        return currentCount + 1;
      });
      if (!txRes.committed) {
        quotaAllowed = false;
      }
    } catch (_err) {
      // Fail open only if RTDB quota check is temporarily unavailable
      quotaAllowed = true;
    }

    if (!quotaAllowed) {
      res.status(429).json({
        error: "AI_QUOTA_REACHED",
        limit: monthlyLimit,
        month: monthKey,
      });
      return;
    }

    let apiKey = (geminiApiKeySecret.value() || process.env.GEMINI_API_KEY || "").trim();
    if (!apiKey) {
      try {
        const snap = await db.ref("/secure_config/gemini_api_key").get();
        if (snap.exists()) {
          apiKey = (snap.val() || "").toString().trim();
        }
      } catch (_e) {}
    }

    if (!apiKey) {
      res.status(503).json({ error: "Server Gemini API key not configured" });
      return;
    }

    const requestedModel = ((req.body && req.body.model) || DEFAULT_GEMINI_MODEL).toString().trim();
    const model = ALLOWED_GEMINI_MODELS.has(requestedModel) ? requestedModel : DEFAULT_GEMINI_MODEL;
    const payload = req.body && req.body.payload;
    if (!payload || typeof payload !== "object") {
      res.status(400).json({ error: "Invalid Gemini payload" });
      return;
    }

    try {
      const url = `https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent?key=${encodeURIComponent(apiKey)}`;
      const upstream = await fetch(url, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
      const text = await upstream.text();
      res.status(upstream.status).type("application/json").send(text);
    } catch (_err) {
      res.status(502).json({ error: "Upstream Gemini request failed" });
    }
  }
);

/**
 * Validates or joins an existing family safely via Admin SDK so database rules
 * never expose arbitrary self-insertion into another household's members list.
 */
exports.joinFamilyByCode = onRequest(
  { timeoutSeconds: 20, cors: false },
  async (req, res) => {
    if (req.method !== "POST") {
      res.status(405).json({ error: "Method not allowed" });
      return;
    }

    const decoded = await verifyBearerToken(req, res);
    if (!decoded) return;

    const uid = decoded.uid;
    const body = req.body || {};
    const action = (body.action || "join").toString().trim().toLowerCase();
    const rawCode = (body.familyCode || "").toString().trim().toUpperCase();
    const cleanCode = rawCode.replace(/[^A-Z0-9-]/g, "");

    if (cleanCode.length < 4 || cleanCode.length > 24) {
      res.status(400).json({ ok: false, valid: false, error: "INVALID_FAMILY_CODE" });
      return;
    }

    const db = getDatabase();
    const famRef = db.ref(`/families/${cleanCode}`);
    const [membersSnap, settingsSnap, categoriesSnap] = await Promise.all([
      famRef.child("members").get(),
      famRef.child("app_settings").get(),
      famRef.child("categories").limitToFirst(1).get(),
    ]);

    const exists = membersSnap.exists() || settingsSnap.exists() || categoriesSnap.exists();
    if (!exists) {
      res.status(404).json({ ok: false, valid: false, error: "FAMILY_NOT_FOUND" });
      return;
    }

    const familyName = settingsSnap.child("family_name/value").val() || "";
    const householdConfig = {
      countryCode: settingsSnap.child("country_code/value").val() || "",
      primaryCurrency: settingsSnap.child("primary_currency/value").val() || "",
      secondaryCurrency: settingsSnap.child("secondary_currency/value").val() || "",
    };

    if (action === "validate_only") {
      res.status(200).json({
        ok: true,
        valid: true,
        familyId: cleanCode,
        familyName,
        householdConfig,
      });
      return;
    }

    const leavePreviousFamily = body.leavePreviousFamily === true;
    const userName = (body.userName || "").toString().trim();

    if (leavePreviousFamily) {
      try {
        const oldFidSnap = await db.ref(`/users/${uid}/familyId`).get();
        const oldFid = oldFidSnap.exists() ? (oldFidSnap.val() || "").toString().trim() : "";
        if (oldFid && oldFid !== cleanCode) {
          await Promise.all([
            db.ref(`/families/${oldFid}/members/${uid}`).remove(),
            db.ref(`/families/${oldFid}/fcm_tokens/${uid}`).remove(),
          ]);
        }
      } catch (_e) {}
    }

    const updates = {};
    updates[`/families/${cleanCode}/members/${uid}`] = true;
    updates[`/users/${uid}/familyId`] = cleanCode;
    updates[`/users/${uid}/joinedAt`] = Date.now();
    if (userName && !userName.includes("@")) {
      updates[`/users/${uid}/userName`] = userName;
    }
    await db.ref().update(updates);

    try {
      const existingClaims = (await getAuth().getUser(uid)).customClaims || {};
      await getAuth().setCustomUserClaims(uid, { ...existingClaims, familyId: cleanCode });
    } catch (_e) {}

    res.status(200).json({
      ok: true,
      valid: true,
      familyId: cleanCode,
      familyName,
      householdConfig,
    });
  }
);

exports.leaveFamily = onRequest(
  { timeoutSeconds: 15, cors: false },
  async (req, res) => {
    if (req.method !== "POST") {
      res.status(405).json({ error: "Method not allowed" });
      return;
    }

    const decoded = await verifyBearerToken(req, res);
    if (!decoded) return;

    const uid = decoded.uid;
    const db = getDatabase();
    const userFidSnap = await db.ref(`/users/${uid}/familyId`).get();
    const requestedFid = ((req.body && req.body.familyId) || "").toString().trim();
    const targetFid = requestedFid || (userFidSnap.exists() ? (userFidSnap.val() || "").toString().trim() : "");

    if (targetFid) {
      await Promise.all([
        db.ref(`/families/${targetFid}/members/${uid}`).remove(),
        db.ref(`/families/${targetFid}/fcm_tokens/${uid}`).remove(),
      ]);
    }
    res.status(200).json({ ok: true });
  }
);

exports.notifyAssignedChore = onValueCreated(
  "/families/{familyId}/chores/{choreId}",
  async (event) => {
    const chore = event.data.val();
    if (!chore || chore.isPrivate === true || chore.isCompleted === true) {
      return null;
    }

    const familyId = event.params.familyId;
    const choreId = event.params.choreId;
    const title = (chore.title || "Nueva tarea").toString().trim();
    const assignedTo = (chore.assignedTo || "Todos").toString().trim();
    const assignedToUid = (chore.assignedToUid || "").toString().trim();
    const createdBy = (chore.createdBy || "").toString().trim();
    const createdByUid = (chore.createdByUid || "").toString().trim();
    const priority = (chore.priority || "Medio").toString().trim();

    const tokensSnap = await getDatabase()
      .ref(`/families/${familyId}/fcm_tokens`)
      .get();

    if (!tokensSnap.exists()) {
      return null;
    }

    const creatorNorm = normalizeAlias(createdBy);
    const assignedNorm = normalizeAlias(assignedTo);
    const forAll = isAssignedToAll(assignedTo) && !assignedToUid;

    const targetTokens = [];
    const uidByToken = new Map();

    tokensSnap.forEach((child) => {
      const entry = child.val();
      if (!entry || !entry.token) return;
      const tokenUid = (entry.uid || child.key || "").toString().trim();
      const memberNorm = normalizeAlias(entry.normalizedName || entry.userName || "");

      if (createdByUid && tokenUid && createdByUid === tokenUid) {
        return;
      }
      if (!createdByUid && creatorNorm && memberNorm && memberNorm === creatorNorm) {
        return;
      }

      const matchesUid = Boolean(assignedToUid && tokenUid && assignedToUid === tokenUid);
      const matchesAlias = Boolean(assignedNorm && memberNorm && memberNorm === assignedNorm);
      if (forAll || matchesUid || matchesAlias) {
        targetTokens.push(entry.token);
        uidByToken.set(entry.token, child.key);
      }
    });

    if (targetTokens.length === 0) {
      return null;
    }

    const creatorLabel = createdBy.split("@")[0].trim() || "Fami";
    const notifTitle = forAll
      ? "🏡 Nueva tarea / New Chore"
      : "📌 Tarea asignada / Assigned to you";
    const notifBody = `${creatorLabel}: "${title}" (${priority})`;

    const response = await getMessaging().sendEachForMulticast({
      tokens: targetTokens,
      notification: {
        title: notifTitle,
        body: notifBody,
      },
      data: {
        choreId,
        title,
        assignedTo,
        createdBy,
        priority,
        tab: "tareas",
        open_tab: "tareas",
      },
      android: {
        priority: "high",
        notification: {
          channelId: "fami_tasks_channel",
          color: "#FF6B57",
        },
      },
    });

    const cleanup = [];
    response.responses.forEach((res, idx) => {
      if (!res.success && res.error) {
        const code = res.error.code || "";
        if (
          code === "messaging/registration-token-not-registered" ||
          code === "messaging/invalid-registration-token"
        ) {
          const uid = uidByToken.get(targetTokens[idx]);
          if (uid) {
            cleanup.push(
              getDatabase().ref(`/families/${familyId}/fcm_tokens/${uid}`).remove()
            );
          }
        }
      }
    });
    if (cleanup.length > 0) {
      await Promise.all(cleanup);
    }

    return null;
  }
);

/**
 * Endpoint protegido para exportar métricas mensuales anónimas (/analytics_monthly)
 * hacia Google Sheets. Exige custom claim `admin === true` o header `x-fami-admin-secret`.
 */
exports.syncAnalyticsToSheet = onRequest(
  { timeoutSeconds: 30, cors: false },
  async (req, res) => {
    if (req.method !== "POST") {
      res.status(405).json({ error: "Method not allowed" });
      return;
    }

    const db = getDatabase();
    const secretHeader = (req.headers["x-fami-admin-secret"] || "").toString().trim();
    let authorized = false;

    if (secretHeader) {
      const storedSecretSnap = await db.ref("/secure_config/analytics_admin_secret").get();
      const expectedSecret = storedSecretSnap.exists() ? (storedSecretSnap.val() || "").toString().trim() : "";
      if (expectedSecret && secretHeader === expectedSecret) {
        authorized = true;
      }
    }

    if (!authorized) {
      const decoded = await verifyBearerToken(req, res);
      if (!decoded) return;
      if (decoded.admin !== true) {
        res.status(403).json({ error: "Admin privileges required" });
        return;
      }
    }

    const targetMonth = ((req.body && req.body.month) || currentMonthKeyUtc()).toString().trim();

    const [analyticsSnap, webhookSnap] = await Promise.all([
      db.ref(`/analytics_monthly/${targetMonth}/features`).get(),
      db.ref("/config/analytics_sheet_webhook").get(),
    ]);

    const features = analyticsSnap.exists() ? analyticsSnap.val() : {};
    const webhookUrl = webhookSnap.exists() ? (webhookSnap.val() || "").toString().trim() : "";

    if (!webhookUrl.startsWith("https://")) {
      res.status(200).json({
        synced: false,
        month: targetMonth,
        features,
        message: "Configura /config/analytics_sheet_webhook en Firebase RTDB con la URL de tu Google Apps Script.",
      });
      return;
    }

    try {
      const upstream = await fetch(webhookUrl, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          month: targetMonth,
          syncedAt: new Date().toISOString(),
          features,
        }),
      });
      const text = await upstream.text();
      res.status(upstream.ok ? 200 : 502).json({
        synced: upstream.ok,
        month: targetMonth,
        upstreamStatus: upstream.status,
        upstreamBody: text.slice(0, 300),
      });
    } catch (err) {
      res.status(502).json({ synced: false, error: err.message });
    }
  }
);
