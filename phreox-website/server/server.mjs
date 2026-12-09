// The server of phreox.com: serves the built website (./site), keeps the login in a cookie, passes the calls of the pages to
// phreox-service and hands out the downloads of the release channels. No dependencies: Node 22 is enough.
//
//   PHREOX_SITE_GATE=1 (default)  everything needs a Phreox account with the team flag, until the site is opened with PHREOX_SITE_GATE=0
//   PHREOX_SERVICE_URL            the service that knows the accounts and keeps the news
//   PHREOX_SITE_HOST              the domain (phreox.com): www. and other names are sent there
//   PHREOX_UPDATE_REPO / _TOKEN   the releases repository the downloads come from, and the token for it while it is private
import { createReadStream } from "node:fs";
import { stat } from "node:fs/promises";
import { createServer } from "node:http";
import path from "node:path";
import { Readable } from "node:stream";
import { fileURLToPath } from "node:url";

const root = path.join(path.dirname(fileURLToPath(import.meta.url)), "site");
const env = process.env;
const port = Number(env.SERVER_PORT ?? env.PORT ?? 8080);
const service = (env.PHREOX_SERVICE_URL ?? "https://service.phreox.talk").replace(/\/+$/, "");
const siteHost = (env.PHREOX_SITE_HOST ?? "").trim().toLowerCase();
const gated = env.PHREOX_SITE_GATE !== "0";
const repo = env.PHREOX_UPDATE_REPO ?? "Phreox/releases";
const githubToken = env.PHREOX_UPDATE_TOKEN ?? "";
const githubApi = (env.PHREOX_UPDATE_API ?? "https://api.github.com").replace(/\/+$/, "");
const version = env.PHREOX_SITE_VERSION ?? "";

const cookieName = "phreox_site";
const maxBody = 256 * 1024;
const sessionCheckMillis = 60_000;
const releasesMillis = 60_000;
const channels = {
  release: /^\d+\.\d+\.\d+$/,
  beta: /^\d+\.\d+\.\d+-(beta|pre|rc)\.\d+$/,
  alpha: /^\d+\.\d+\.\d+-(alpha|pre\.alpha)\.\d+$/,
  dev: /^\d+\.\d+\.\d+-dev\.[0-9a-f]{8}$/,
};
const platforms = { AppImage: "linux", exe: "windows", dmg: "macos", apk: "android" };

const types = {
  ".html": "text/html; charset=utf-8", ".js": "text/javascript; charset=utf-8", ".css": "text/css; charset=utf-8", ".json": "application/json",
  ".svg": "image/svg+xml", ".png": "image/png", ".webp": "image/webp", ".ico": "image/x-icon", ".woff2": "font/woff2", ".txt": "text/plain; charset=utf-8",
  ".webmanifest": "application/manifest+json", ".xml": "application/xml",
};

// What a visitor may fetch before they have logged in: the page of the login and its few files.
const openPaths = new Set(["/gate.js", "/gate.css", "/phreox-logo.png", "/phreox-logo.svg", "/favicon.ico", "/healthz"]);

const securityHeaders = {
  "X-Content-Type-Options": "nosniff",
  "X-Frame-Options": "DENY",
  "Referrer-Policy": "same-origin",
  "Permissions-Policy": "camera=(), microphone=(), geolocation=()",
  "Content-Security-Policy": "default-src 'self'; img-src 'self' data:; style-src 'self' 'unsafe-inline'; script-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'self'; form-action 'self'",
};

// ---- helpers -------------------------------------------------------------------------------------------------------

function send(response, status, body, headers = {}) {
  response.writeHead(status, { ...securityHeaders, ...headers });
  response.end(body);
}

function json(response, status, value, headers = {}) {
  send(response, status, JSON.stringify(value), { "Content-Type": "application/json", "Cache-Control": "no-store", ...headers });
}

function cookies(request) {
  return Object.fromEntries((request.headers.cookie ?? "").split(";").map((part) => part.trim().split(/=(.*)/s).slice(0, 2)).filter(([name]) => name));
}

function secure(request) {
  return request.headers["x-forwarded-proto"] === "https" || (siteHost !== "" && request.headers.host === siteHost);
}

function sessionCookie(request, token, maxAge) {
  return `${cookieName}=${token}; Path=/; HttpOnly; SameSite=Lax; Max-Age=${maxAge}${secure(request) ? "; Secure" : ""}`;
}

async function readBody(request) {
  const parts = [];
  let size = 0;

  for await (const part of request) {
    size += part.length;

    if (size > maxBody) throw Object.assign(new Error("Body too large"), { status: 413 });

    parts.push(part);
  }

  return Buffer.concat(parts).toString("utf8");
}

// ---- the services of the cluster ----------------------------------------------------------------------------------------
//
// PHREOX_SERVICE_URL is the entry point. A cluster names its services there (GET /service/roots); this server stays with the one it
// talks to (the second factor of an admin is remembered by that one) and goes to the next when it does not answer, so the dashboard
// stays usable while a service is away.

const downMillis = 15_000;
const rootsMillis = 60_000;
const rootsRetryMillis = 10_000;
const maxTries = 3;
const gone = new Set([502, 503, 504]);
const mesh = { roots: [], current: service, down: new Map(), askAt: 0 };

/** The address of a service in the form it is called by, or null for one this server must not go to. */
function acceptable(address) {
  try {
    const url = new URL(String(address));

    if (url.username || url.password || url.search || url.hash || !["", "/"].includes(url.pathname)) return null;
    if (url.protocol !== "https:" && !(url.protocol === "http:" && service.startsWith("http://"))) return null;

    return url.origin;
  } catch {
    return null;
  }
}

function isDown(base) {
  return (mesh.down.get(base) ?? 0) > Date.now();
}

/** The services in the order they are tried: the one in use, the others of the cluster, the entry point; those that did not answer last. */
function candidates() {
  const all = [...new Set([mesh.current, ...mesh.roots, service])];

  return [...all.filter((base) => !isDown(base)), ...all.filter(isDown)];
}

function markDown(base) {
  mesh.down.set(base, Date.now() + downMillis);
  mesh.askAt = Math.min(mesh.askAt, Date.now() + rootsRetryMillis);
}

async function fetchService(base, method, pathname, token, body) {
  const response = await fetch(`${base}/api/v1${pathname}`, {
    method,
    headers: { Accept: "application/json", ...(token ? { Authorization: `Bearer ${token}` } : {}), ...(body === undefined ? {} : { "Content-Type": "application/json" }) },
    body,
    signal: AbortSignal.timeout(15_000),
  });

  return { status: response.status, text: await response.text() };
}

/** Asks which services are up, when the last answer is old. */
async function askEntryPoint() {
  if (Date.now() < mesh.askAt) return;

  mesh.askAt = Date.now() + rootsRetryMillis;

  for (const base of candidates().slice(0, maxTries)) {
    try {
      const { status, text } = await fetchService(base, "GET", "/service/roots");

      if (gone.has(status)) {
        markDown(base);
        continue;
      }
      if (status === 200) {
        const answer = JSON.parse(text);

        mesh.roots = [...new Set((Array.isArray(answer.roots) ? answer.roots : []).map(acceptable).filter(Boolean))].slice(0, 8);
        mesh.askAt = Date.now() + (Number(answer.ttlSeconds) > 0 ? Number(answer.ttlSeconds) * 1000 : rootsMillis);
      }

      return;
    } catch {
      markDown(base);
    }
  }
}

/** A call to the service. Returns its status and its answer as text. */
async function callService(method, pathname, token, body) {
  await askEntryPoint();

  let answer = null;
  let failure = null;

  for (const base of candidates().slice(0, maxTries)) {
    try {
      answer = await fetchService(base, method, pathname, token, body);
    } catch (error) {
      failure = error;
      markDown(base);
      continue;
    }

    if (gone.has(answer.status)) {
      markDown(base);
      continue;
    }

    mesh.down.delete(base);
    mesh.current = base;

    return answer;
  }

  if (answer) return answer;

  throw failure ?? new Error("No service answers");
}

// ---- the session ---------------------------------------------------------------------------------------------------

const sessions = new Map();

/** What the service says about this session, asked at most once a minute per token. Null when the session is not valid. */
async function sessionOf(token) {
  if (!token) return null;

  const known = sessions.get(token);

  if (known && known.until > Date.now()) return known.me;

  try {
    const [meAnswer, badgesAnswer] = await Promise.all([
      callService("GET", "/admin/me", token),
      callService("GET", "/badges/me", token).catch(() => null),
    ]);
    const badges = badgesAnswer?.status === 200 ? Object.keys(JSON.parse(badgesAnswer.text).grants ?? {}) : [];
    const me = meAnswer.status === 200 ? { ...JSON.parse(meAnswer.text), badges } : null;

    sessions.set(token, { me, until: Date.now() + sessionCheckMillis });

    if (sessions.size > 2000) for (const [key, value] of sessions) if (value.until < Date.now()) sessions.delete(key);

    return me;
  } catch {
    return known?.me ?? null;
  }
}

function isTester(me) {
  return Boolean(me && (me.badges?.includes("tester") || me.flags?.includes("team") || me.flags?.includes("super-admin")));
}

async function allowed(request) {
  const me = await sessionOf(cookies(request)[cookieName]);

  if (!me) return null;

  return !gated || me.flags.includes("team") ? me : null;
}

async function login(request, response) {
  let credentials;

  try {
    credentials = JSON.parse(await readBody(request));
  } catch {
    return json(response, 400, { error: "Bad request" });
  }

  const { status, text } = await callService("POST", "/auth/login", null, JSON.stringify({ username: credentials.username, password: credentials.password, code: credentials.code || undefined }));

  if (status !== 200) return send(response, status, text, { "Content-Type": "application/json", "Cache-Control": "no-store" });

  const session = JSON.parse(text);
  const me = await sessionOf(session.token);

  // The site is for the team for now: somebody else's right password opens nothing, and their session does not stay.
  if (gated && !me?.flags.includes("team")) {
    await callService("POST", "/auth/logout", session.token).catch(() => undefined);
    sessions.delete(session.token);

    return json(response, 403, { error: "team-only" });
  }

  json(response, 200, { username: session.username, flags: me?.flags ?? [] }, { "Set-Cookie": sessionCookie(request, session.token, Math.max(60, Math.floor((session.expiresAt - Date.now()) / 1000))) });
}

/** Mails the code for the second step to an account that uses codes by mail (the service checks the password first). */
async function loginCode(request, response) {
  let credentials;

  try {
    credentials = JSON.parse(await readBody(request));
  } catch {
    return json(response, 400, { error: "Bad request" });
  }

  const { status, text } = await callService("POST", "/auth/login/email-code", null, JSON.stringify({ username: credentials.username, password: credentials.password }));

  send(response, status === 204 ? 200 : status, status === 204 || !text ? "{}" : text, { "Content-Type": "application/json", "Cache-Control": "no-store" });
}

async function logout(request, response) {
  const token = cookies(request)[cookieName];

  if (token) {
    await callService("POST", "/auth/logout", token).catch(() => undefined);
    sessions.delete(token);
  }

  json(response, 200, { ok: true }, { "Set-Cookie": sessionCookie(request, "", 0) });
}

// ---- the calls of the pages ----------------------------------------------------------------------------------------

const proxied = [
  { methods: ["GET"], pattern: /^\/news(\/[A-Za-z0-9-]+)?$/, open: true },
  { methods: ["POST", "PUT", "DELETE"], pattern: /^\/news(\/[A-Za-z0-9-]+)?$/ },
  { methods: ["GET", "POST", "PUT", "DELETE"], pattern: /^\/admin\/[A-Za-z0-9/_-]*$/ },
];

async function api(request, response, url, me) {
  const pathname = url.pathname.slice("/_api".length);
  const rule = proxied.find((entry) => entry.methods.includes(request.method) && entry.pattern.test(pathname));

  if (pathname === "/releases" && request.method === "GET") {
    const tester = isTester(me);
    // The address of the file at GitHub stays here: the pages only get the address of the download of this server.
    const visible = Object.fromEntries(
      Object.entries(await releases())
        .filter(([channel]) => channel !== "dev" || tester)
        .map(([channel, release]) => [channel, { ...release, assets: release.assets.map(({ api: _hidden, ...asset }) => asset) }]),
    );

    return json(response, 200, visible, { "Cache-Control": tester ? "private, no-store" : "public, max-age=60" });
  }
  if (pathname === "/status" && request.method === "GET") {
    const fresh = url.searchParams.get("fresh") === "1";

    return json(response, 200, await liveStatus(fresh), { "Cache-Control": "no-store" });
  }
  if (!rule) return json(response, 404, { error: "Not found" });

  if (request.method !== "GET") {
    // A page of another site cannot send this header without our permission, and a cookie alone is not enough.
    const origin = request.headers.origin;

    if (request.headers["x-phreox-site"] !== "1" || (origin && new URL(origin).host !== request.headers.host)) return json(response, 403, { error: "Forbidden" });
  }

  const token = cookies(request)[cookieName];

  if (!rule.open && !token) return json(response, 401, { error: "Not logged in" });

  const body = request.method === "GET" || request.method === "DELETE" ? undefined : await readBody(request);
  const { status, text } = await callService(request.method, pathname + url.search, token, body);

  // The elevation of the second factor changed: ask the service again next time.
  if (pathname.startsWith("/admin/mfa")) sessions.delete(token);
  // The time of the second factor is over: what this server remembers of the session is old.
  if (status === 403 && text.includes("mfa-required")) sessions.delete(token);

  send(response, status, text, { "Content-Type": "application/json", "Cache-Control": "no-store" });
}

// ---- live status ---------------------------------------------------------------------------------------------------

const statusCacheMillis = 15_000;
const statusFreshMinMillis = 5_000;
let statusCache = { checkedAt: 0, value: null };

async function probeJson(url) {
  const started = performance.now();

  try {
    const response = await fetch(url, { headers: { Accept: "application/json" }, signal: AbortSignal.timeout(5_000) });
    const latencyMs = Math.max(1, Math.round(performance.now() - started));
    const text = await response.text();
    let data = null;

    try { data = JSON.parse(text); } catch { /* non-JSON error body */ }

    return { ok: response.ok, status: response.status, latencyMs, data };
  } catch {
    return { ok: false, status: 0, latencyMs: null, data: null };
  }
}

async function probeHead(url) {
  const started = performance.now();

  try {
    const response = await fetch(url, { method: "HEAD", redirect: "follow", signal: AbortSignal.timeout(5_000) });

    return { ok: response.ok, status: response.status, latencyMs: Math.max(1, Math.round(performance.now() - started)) };
  } catch {
    return { ok: false, status: 0, latencyMs: null };
  }
}

async function liveStatus(fresh = false) {
  const now = Date.now();
  const maxAge = fresh ? statusFreshMinMillis : statusCacheMillis;

  if (statusCache.value && now - statusCache.checkedAt < maxAge) return statusCache.value;

  await askEntryPoint();

  const origins = [...new Set([service, ...mesh.roots])].slice(0, 8);
  const [nodeProbes, watchProbe, webProbe, rels] = await Promise.all([
    Promise.all(origins.map(async (origin) => {
      const probe = await probeJson(`${origin}/api/v1/health`);
      const running = probe.ok && probe.data?.status === "RUNNING";
      const state = running ? "operational" : probe.ok ? "degraded" : "outage";

      return {
        name: new URL(origin).host,
        state,
        latencyMs: probe.latencyMs,
        uptimeMs: typeof probe.data?.uptime === "number" ? probe.data.uptime : null,
        httpStatus: probe.status,
      };
    })),
    (async () => {
      const started = performance.now();

      try {
        const answer = await callService("GET", "/watch/time");

        return { ok: answer.status === 200, latencyMs: Math.max(1, Math.round(performance.now() - started)), status: answer.status };
      } catch {
        return { ok: false, latencyMs: null, status: 0 };
      }
    })(),
    probeHead("https://phreox.talk"),
    releases(),
  ]);

  const healthyNodes = nodeProbes.filter((node) => node.state === "operational");
  const bestNode = healthyNodes.slice().sort((a, b) => (a.latencyMs ?? 9999) - (b.latencyMs ?? 9999))[0] ?? nodeProbes[0];
  const gatewayState = healthyNodes.length === nodeProbes.length && nodeProbes.length > 0
    ? "operational"
    : healthyNodes.length > 0
      ? "degraded"
      : "outage";
  const latestVersion = rels.release?.version ?? rels.beta?.version ?? rels.alpha?.version ?? null;

  const services = [
    { id: "gateway", state: gatewayState, latencyMs: bestNode?.latencyMs ?? null, uptimeMs: bestNode?.uptimeMs ?? null },
    { id: "voice", state: gatewayState, latencyMs: bestNode?.latencyMs ?? null, uptimeMs: bestNode?.uptimeMs ?? null },
    { id: "watch", state: watchProbe.ok ? "operational" : gatewayState === "outage" ? "outage" : "degraded", latencyMs: watchProbe.latencyMs },
    { id: "updates", state: latestVersion ? "operational" : "degraded", latencyMs: null, detail: latestVersion },
    { id: "webapp", state: webProbe.ok ? "operational" : "degraded", latencyMs: webProbe.latencyMs },
    { id: "website", state: "operational", latencyMs: 1, detail: version || null },
  ];

  const states = services.map((entry) => entry.state);
  const overall = states.includes("outage") ? "outage" : states.includes("degraded") ? "degraded" : "operational";
  const value = { overall, checkedAt: Date.now(), services, nodes: nodeProbes };

  statusCache = { checkedAt: value.checkedAt, value };

  return value;
}

// ---- the downloads -------------------------------------------------------------------------------------------------

let cached = { until: 0, value: null, etag: null };

function githubHeaders(accept = "application/vnd.github+json") {
  return { Accept: accept, ...(githubToken ? { Authorization: `Bearer ${githubToken}` } : {}), "User-Agent": "phreox-website" };
}

/** The newest release of each channel (dev is only handed out to testers) with its files, and the checksum of each file. */
async function releases() {
  if (cached.value && cached.until > Date.now()) return cached.value;

  try {
    const response = await fetch(`${githubApi}/repos/${repo}/releases?per_page=60`, { headers: { ...githubHeaders(), ...(cached.etag ? { "If-None-Match": cached.etag } : {}) }, signal: AbortSignal.timeout(15_000) });

    if (response.status === 304 && cached.value) {
      cached.until = Date.now() + releasesMillis;

      return cached.value;
    }

    if (!response.ok) throw new Error(`GitHub answered ${response.status}`);

    const list = await response.json();
    const value = {};

    for (const [channel, pattern] of Object.entries(channels)) {
      const release = list.find((entry) => !entry.draft && pattern.test(entry.tag_name));

      if (!release) continue;

      const sums = await checksums(release);

      value[channel] = {
        version: release.tag_name,
        publishedAt: release.published_at,
        assets: release.assets
          .filter((asset) => platforms[asset.name.split(".").pop()] && asset.name.startsWith("phreox-"))
          .map((asset) => ({ platform: platforms[asset.name.split(".").pop()], name: asset.name, size: asset.size, sha256: sums.get(asset.name) ?? null, url: `/download/${channel}/${encodeURIComponent(asset.name)}`, api: asset.url })),
      };
    }

    cached = { until: Date.now() + releasesMillis, value, etag: response.headers.get("etag") };

    return value;
  } catch (error) {
    console.error("Releases:", error.message);

    return cached.value ?? {};
  }
}

async function checksums(release) {
  const file = release.assets.find((asset) => asset.name === "SHA256SUMS");
  const result = new Map();

  if (!file) return result;

  try {
    const response = await fetch(file.url, { headers: githubHeaders("application/octet-stream"), signal: AbortSignal.timeout(15_000) });

    for (const line of (await response.text()).split("\n")) {
      const [hash, name] = line.trim().split(/\s+\*?/);

      if (hash && name) result.set(name, hash);
    }
  } catch {
    // Without checksums the downloads still work.
  }

  return result;
}

async function download(request, response, url, me) {
  const [, , channel, encoded] = url.pathname.split("/");

  if (channel === "dev" && !isTester(me)) return send(response, 403, "Forbidden", { "Content-Type": "text/plain" });

  const name = decodeURIComponent(encoded ?? "");
  const asset = (await releases())[channel]?.assets.find((entry) => entry.name === name);

  if (!asset) return send(response, 404, "Not found", { "Content-Type": "text/plain" });

  const upstream = await fetch(asset.api, { headers: githubHeaders("application/octet-stream"), redirect: "follow" });

  if (!upstream.ok || !upstream.body) return send(response, 502, "The file is not available", { "Content-Type": "text/plain" });

  response.writeHead(200, {
    ...securityHeaders,
    "Content-Type": "application/octet-stream",
    "Content-Disposition": `attachment; filename="${name.replace(/[^A-Za-z0-9._-]/g, "_")}"`,
    "Cache-Control": "no-store",
    ...(upstream.headers.get("content-length") ? { "Content-Length": upstream.headers.get("content-length") } : {}),
  });

  if (request.method === "HEAD") return response.end();

  Readable.fromWeb(upstream.body).on("error", () => response.destroy()).pipe(response);
}

// ---- the files -----------------------------------------------------------------------------------------------------

async function fileFor(pathname) {
  const target = path.join(root, path.normalize(decodeURIComponent(pathname)));

  if (target !== root && !target.startsWith(root + path.sep)) return null;

  const info = await stat(target).catch(() => null);

  return info?.isFile() ? { target, size: info.size } : null;
}

async function serveFile(request, response, pathname, extra = {}) {
  const found = await fileFor(pathname);

  if (!found) return false;

  response.writeHead(200, {
    ...securityHeaders,
    "Content-Type": types[path.extname(found.target)] ?? "application/octet-stream",
    "Content-Length": found.size,
    "Cache-Control": pathname.startsWith("/assets/") ? "public, max-age=31536000, immutable" : "no-cache",
    ...extra,
  });

  if (request.method === "HEAD") response.end();
  else createReadStream(found.target).pipe(response);

  return true;
}

function robots() {
  return gated ? "User-agent: *\nDisallow: /\n" : `User-agent: *\nAllow: /\nDisallow: /dashboard\nDisallow: /_api/\n${siteHost ? `Sitemap: https://${siteHost}/sitemap.xml\n` : ""}`;
}

function sitemap() {
  const pages = ["/", "/features", "/ember", "/volt", "/glimmer", "/download", "/news", "/support", "/status", "/safety", "/about"];

  return `<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n${pages.map((page) => `  <url><loc>https://${siteHost}${page}</loc></url>`).join("\n")}\n</urlset>\n`;
}

// ---- the server ----------------------------------------------------------------------------------------------------

createServer(async (request, response) => {
  try {
    const url = new URL(request.url ?? "/", "http://localhost");
    const host = (request.headers.host ?? "").split(":")[0].toLowerCase();

    if (url.pathname === "/healthz") return send(response, 200, "ok", { "Content-Type": "text/plain" });

    // One domain: phreox.com. www. and any other name go there (not localhost, so the site can be tried next to the server).
    if (siteHost && host !== siteHost && host !== "localhost" && host !== "127.0.0.1" && !/^\d+\.\d+\.\d+\.\d+$/.test(host)) {
      return send(response, 308, "", { Location: `https://${siteHost}${url.pathname}${url.search}` });
    }

    if (url.pathname === "/_auth/login" && request.method === "POST") return await login(request, response);
    if (url.pathname === "/_auth/login/email-code" && request.method === "POST") return await loginCode(request, response);
    if (url.pathname === "/_auth/logout" && request.method === "POST") return await logout(request, response);
    if (url.pathname === "/robots.txt") return send(response, 200, robots(), { "Content-Type": "text/plain; charset=utf-8" });

    const me = await allowed(request);

    if (url.pathname === "/_auth/me") return me ? json(response, 200, me) : json(response, 401, { error: "Not logged in" });

    if (!me && gated && !openPaths.has(url.pathname)) {
      // The login page for people, a plain refusal for everything else.
      if (request.method === "GET" && path.extname(url.pathname) === "" && !url.pathname.startsWith("/_") && !url.pathname.startsWith("/download")) {
        if (await serveFile(request, response, "/gate.html", { "Cache-Control": "no-store" })) return;
      }

      return json(response, 401, { error: "Not logged in" });
    }

    if (request.method !== "GET" && request.method !== "HEAD" && !url.pathname.startsWith("/_api/")) return send(response, 405, "", { Allow: "GET, HEAD" });
    if (url.pathname.startsWith("/_api/")) return await api(request, response, url, me);
    if (url.pathname.startsWith("/download/")) return await download(request, response, url, me);
    if (url.pathname === "/sitemap.xml" && siteHost && !gated) return send(response, 200, sitemap(), { "Content-Type": "application/xml" });
    if (url.pathname === "/version.json") return json(response, 200, { version });
    if (await serveFile(request, response, url.pathname)) return;

    // The pages route in the browser: any path without an extension is the app.
    if (path.extname(url.pathname) === "" && await serveFile(request, response, "/index.html")) return;

    send(response, 404, "Not found", { "Content-Type": "text/plain" });
  } catch (error) {
    console.error(error);
    json(response, error.status ?? 500, { error: error.status === 413 ? "Too large" : "Something went wrong" });
  }
}).listen(port, "0.0.0.0", () => console.log(`Phreox website: listening on ${port}${gated ? " (team only)" : ""}`));
