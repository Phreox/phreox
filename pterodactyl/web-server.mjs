// The web server of phreox.talk: serves the built app (./site) without any dependency. Unknown paths answer index.html, because the
// app routes in the browser. The files under /assets have a hash in their name and may be cached for good, everything else may not.
import { createHash } from "node:crypto";
import { createReadStream, readFileSync } from "node:fs";
import { readFile, stat } from "node:fs/promises";
import { createServer, request as httpRequest } from "node:http";
import { request as httpsRequest } from "node:https";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { promisify } from "node:util";
import { brotliCompress, constants as zlibConstants, gzip } from "node:zlib";

const root = path.join(path.dirname(fileURLToPath(import.meta.url)), "site");
const port = Number(process.env.SERVER_PORT ?? process.env.PORT ?? 8080);

// What the open pages compare with the version they were loaded with (GET /version): a page that finds another one reloads itself, so an
// update of the server reaches every open tab. PHREOX_WEB_VERSION names it (the release, as run.sh passes it); without it the hash of
// index.html stands in, which changes with every build because it names the hashed assets.
const version = process.env.PHREOX_WEB_VERSION?.trim() || indexHash();

function indexHash() {
  try {
    return createHash("sha256").update(readFileSync(path.join(root, "index.html"))).digest("hex").slice(0, 16);
  } catch {
    return "unknown";
  }
}

// The app is mounted under /app (standalone redirects / -> /app). It talks to the service on the same origin under /app/svc (and legacy /svc):
// the service's own cross-origin rules do not apply then, and the session header and the event stream pass through unchanged.
const APP_BASE = "/app";
const service = new URL(process.env.PHREOX_SERVICE_URL ?? "https://service.phreox.talk");
const SVC_PREFIXES = [`${APP_BASE}/svc`, "/svc"];
const HOP_HEADERS = new Set(["host", "connection", "keep-alive", "origin", "referer", "transfer-encoding", "proxy-connection"]);
const SECURITY_HEADER_NAMES = new Set([
  "content-security-policy",
  "permissions-policy",
  "x-content-type-options",
  "x-frame-options",
  "referrer-policy",
  "strict-transport-security",
]);
const CSP = [
  "default-src 'self'",
  "script-src 'self' 'unsafe-inline' 'wasm-unsafe-eval'",
  "style-src 'self' 'unsafe-inline'",
  "img-src 'self' data: blob: https:",
  "media-src 'self' data: blob: https:",
  "font-src 'self' data: https:",
  "connect-src 'self' blob: https: wss: http://localhost:* http://127.0.0.1:* ws://localhost:* ws://127.0.0.1:*",
  "object-src 'none'",
  "base-uri 'self'",
  "frame-ancestors 'none'",
  "form-action 'self'",
].join("; ");
const PERMISSIONS_POLICY = "camera=(), geolocation=(), payment=(), usb=(), microphone=(self), display-capture=(self), fullscreen=(self)";

function isHttps(request) {
  if (request.socket?.encrypted) return true;
  const proto = String(request.headers["x-forwarded-proto"] ?? "").split(",")[0].trim().toLowerCase();
  return proto === "https";
}

function securityHeaders(request) {
  const headers = {
    "Content-Security-Policy": CSP,
    "Permissions-Policy": PERMISSIONS_POLICY,
    "X-Content-Type-Options": "nosniff",
    "X-Frame-Options": "DENY",
    "Referrer-Policy": "same-origin",
  };
  if (isHttps(request)) {
    headers["Strict-Transport-Security"] = "max-age=31536000; includeSubDomains";
  }
  return headers;
}

function forwardedFor(request) {
  const raw = request.socket?.remoteAddress ?? "";
  const peer = raw.startsWith("::ffff:") ? raw.slice(7) : raw;
  const prior = typeof request.headers["x-forwarded-for"] === "string"
    ? request.headers["x-forwarded-for"].trim()
    : "";
  if (!peer) return prior || null;
  return prior ? `${prior}, ${peer}` : peer;
}

function matchingServicePrefix(rawPathname) {
  return SVC_PREFIXES.find((prefix) => rawPathname === prefix || rawPathname.startsWith(prefix + "/")) ?? null;
}

function validServicePath(rawPathname) {
  const prefix = matchingServicePrefix(rawPathname);
  if (!prefix || !rawPathname.startsWith(prefix + "/")) return null;
  if (/(?:%2e%2e|%2f|%5c|%00|\\|\0)/i.test(rawPathname)) return null;
  const stripped = rawPathname.slice(prefix.length);
  let decoded;
  try {
    decoded = decodeURIComponent(stripped);
  } catch {
    return null;
  }
  if (!decoded.startsWith("/api/") || decoded.includes("\\") || decoded.includes("\0")) return null;
  if (decoded.split("/").some((segment) => segment === "..")) return null;
  return stripped;
}

const types = {
  ".html": "text/html; charset=utf-8", ".js": "text/javascript; charset=utf-8", ".css": "text/css; charset=utf-8", ".json": "application/json",
  ".svg": "image/svg+xml", ".png": "image/png", ".webp": "image/webp", ".ico": "image/x-icon", ".woff2": "font/woff2", ".txt": "text/plain; charset=utf-8",
  ".webmanifest": "application/manifest+json", ".wasm": "application/wasm", ".map": "application/json",
};

const brotliAsync = promisify(brotliCompress);
const gzipAsync = promisify(gzip);

const COMPRESSIBLE = new Set([".wasm", ".js", ".css", ".html", ".json", ".svg", ".txt", ".webmanifest"]);
const COMPRESS_MIN_BYTES = 256;
const COMPRESS_MAX_BYTES = 32 * 1024 * 1024;
const COMPRESSED_CACHE_LIMIT = 32;
const ENCODING_EXT = { br: ".br", gzip: ".gz" };
const compressedCache = new Map();
const compressedInFlight = new Map();

function acceptedEncodings(header) {
  if (typeof header !== "string" || !header) return [];
  const weights = new Map();
  for (const part of header.toLowerCase().split(",")) {
    const [rawName, ...params] = part.trim().split(";");
    const name = rawName.trim();
    if (name !== "br" && name !== "gzip") continue;
    let q = 1;
    for (const param of params) {
      const [key, val] = param.trim().split("=");
      if (key === "q") {
        const parsed = Number(val);
        q = Number.isFinite(parsed) ? parsed : 0;
      }
    }
    weights.set(name, Math.max(weights.get(name) ?? 0, q));
  }
  const br = weights.get("br") ?? 0;
  const gz = weights.get("gzip") ?? 0;
  const ordered = [];
  if (br > 0 && br >= gz) {
    ordered.push("br");
    if (gz > 0) ordered.push("gzip");
  } else {
    if (gz > 0) ordered.push("gzip");
    if (br > 0) ordered.push("br");
  }
  return ordered;
}

async function precompressedFor(target, encodings) {
  for (const encoding of encodings) {
    const candidate = target + ENCODING_EXT[encoding];
    const info = await stat(candidate).catch(() => null);
    if (info?.isFile()) return { encoding, target: candidate, size: info.size };
  }
  return null;
}

function compressBuffer(raw, encoding, hashed) {
  if (encoding === "br") {
    return brotliAsync(raw, {
      params: {
        [zlibConstants.BROTLI_PARAM_QUALITY]: hashed ? 6 : 4,
        [zlibConstants.BROTLI_PARAM_SIZE_HINT]: raw.length,
      },
    });
  }
  return gzipAsync(raw, { level: hashed ? 6 : 5 });
}

async function cachedCompressed(target, encoding) {
  const key = `${encoding}:${target}`;
  const hit = compressedCache.get(key);
  if (hit) {
    compressedCache.delete(key);
    compressedCache.set(key, hit);
    return hit;
  }

  let pending = compressedInFlight.get(key);
  if (!pending) {
    pending = readFile(target)
      .then((raw) => compressBuffer(raw, encoding, true))
      .then((buffer) => {
        if (compressedCache.size >= COMPRESSED_CACHE_LIMIT) {
          compressedCache.delete(compressedCache.keys().next().value);
        }
        compressedCache.set(key, buffer);
        return buffer;
      })
      .finally(() => compressedInFlight.delete(key));
    compressedInFlight.set(key, pending);
  }
  return pending;
}

async function fileFor(pathname) {
  const target = path.join(root, path.normalize(decodeURIComponent(pathname)));

  if (target !== root && !target.startsWith(root + path.sep)) return null;

  const info = await stat(target).catch(() => null);

  return info?.isFile() ? { target, size: info.size } : null;
}

// ---- the services of the cluster ----------------------------------------------------------------------------------------
//
// PHREOX_SERVICE_URL is the entry point. A cluster names its services there (GET /service/roots). A request goes to the service
// this server is with; when that one cannot be reached, to the next one, so the app keeps working while a service is away. The page
// cannot do this itself: the services take no requests of another origin.

const DOWN_MILLIS = 15_000;
const ROOTS_MILLIS = 60_000;
const ROOTS_RETRY_MILLIS = 10_000;
const CONNECT_MILLIS = 4_000;
const MAX_TRIES = 3;
const entry = service.origin;
const mesh = { roots: [], current: entry, down: new Map(), askAt: 0 };

/** The address of a service in the form it is called by, or null for one this server must not go to. */
function acceptable(address) {
  try {
    const url = new URL(String(address));

    if (url.username || url.password || url.search || url.hash || !["", "/"].includes(url.pathname)) return null;
    if (url.protocol !== "https:" && !(url.protocol === "http:" && service.protocol === "http:")) return null;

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
  const all = [...new Set([mesh.current, ...mesh.roots, entry])];

  return [...all.filter((base) => !isDown(base)), ...all.filter(isDown)];
}

function markDown(base) {
  mesh.down.set(base, Date.now() + DOWN_MILLIS);
  mesh.askAt = Math.min(mesh.askAt, Date.now() + ROOTS_RETRY_MILLIS);
}

/** Asks which services are up, when the last answer is old. Nothing waits for it: the next request finds the answer. */
function askEntryPoint() {
  if (Date.now() < mesh.askAt) return;

  mesh.askAt = Date.now() + ROOTS_RETRY_MILLIS;

  const base = candidates()[0];

  fetch(`${base}/api/v1/service/roots`, { headers: { Accept: "application/json" }, signal: AbortSignal.timeout(CONNECT_MILLIS) })
    .then(async (answer) => {
      if (!answer.ok) return;

      const body = await answer.json();

      mesh.roots = [...new Set((Array.isArray(body.roots) ? body.roots : []).map(acceptable).filter(Boolean))].slice(0, 8);
      mesh.askAt = Date.now() + (Number(body.ttlSeconds) > 0 ? Number(body.ttlSeconds) * 1000 : ROOTS_MILLIS);
    })
    .catch(() => markDown(base));
}

/**
 * Passes a request on. The body is sent once the service is reached, so a service that cannot be reached costs nothing of the
 * request and the next one is tried with all of it.
 */
function forward(request, response, svcPath, search, headers, tried = 0, left = candidates().slice(0, MAX_TRIES)) {
  if (tried === 0) askEntryPoint();

  const base = left[tried];

  if (!base) {
    if (!response.headersSent) response.writeHead(502, { ...headers, "Content-Type": "text/plain; charset=utf-8" });
    response.end("The service is not reachable");
    return;
  }

  const target = new URL(base);
  const outgoing = Object.fromEntries(Object.entries(request.headers).filter(([name]) => !HOP_HEADERS.has(name)));
  outgoing.host = target.host;
  const xff = forwardedFor(request);
  if (xff) outgoing["x-forwarded-for"] = xff;
  if (!outgoing["x-forwarded-proto"]) outgoing["x-forwarded-proto"] = isHttps(request) ? "https" : "http";
  const options = {
    method: request.method,
    path: svcPath + search,
    headers: outgoing,
  };
  const send = target.protocol === "http:" ? httpRequest : httpsRequest;
  let reached = false;
  const upstream = send({ ...options, protocol: target.protocol, hostname: target.hostname, port: target.port || undefined }, (answer) => {
    const back = Object.fromEntries(
      Object.entries(answer.headers).filter(([name]) => !HOP_HEADERS.has(name) && !SECURITY_HEADER_NAMES.has(name)),
    );
    response.writeHead(answer.statusCode ?? 502, { ...back, ...headers });
    answer.pipe(response);
  });
  const begin = () => {
    if (reached) return;

    reached = true;
    upstream.setTimeout(0);
    mesh.down.delete(base);
    mesh.current = base;
    request.pipe(upstream);
  };

  upstream.setTimeout(CONNECT_MILLIS, () => {
    if (!reached) upstream.destroy(new Error("The service did not take the connection in time"));
  });
  upstream.on("socket", (socket) => {
    if (socket.connecting) socket.once(target.protocol === "http:" ? "connect" : "secureConnect", begin);
    else begin();
  });
  upstream.on("error", () => {
    if (!reached) {
      // Nothing of the request was sent yet: the next service gets all of it.
      markDown(base);
      forward(request, response, svcPath, search, headers, tried + 1, left);
      return;
    }

    if (!response.headersSent) response.writeHead(502, { ...headers, "Content-Type": "text/plain; charset=utf-8" });
    response.end("The service is not reachable");
  });
  // The page went away (a closed event stream): the connection to the service goes with it.
  response.on("close", () => upstream.destroy());
}

createServer(async (request, response) => {
  const headers = securityHeaders(request);

  let requested;
  try {
    requested = new URL(request.url ?? "/", "http://localhost");
  } catch {
    response.writeHead(400, headers).end("Bad request");
    return;
  }

  if (matchingServicePrefix(requested.pathname)) {
    const svcPath = validServicePath(requested.pathname);
    if (!svcPath) {
      response.writeHead(400, { ...headers, "Content-Type": "text/plain; charset=utf-8" }).end("Invalid service path");
      return;
    }
    forward(request, response, svcPath, requested.search, headers);
    return;
  }

  if (
    (requested.pathname === `${APP_BASE}/version` || requested.pathname === "/version") &&
    (request.method === "GET" || request.method === "HEAD")
  ) {
    const body = JSON.stringify({ version });
    response.writeHead(200, { ...headers, "Content-Type": "application/json", "Content-Length": Buffer.byteLength(body), "Cache-Control": "no-store" });
    response.end(request.method === "HEAD" ? undefined : body);
    return;
  }

  if (requested.pathname === "/" && (request.method === "GET" || request.method === "HEAD")) {
    response.writeHead(302, { ...headers, Location: `${APP_BASE}${requested.search}` });
    response.end();
    return;
  }

  if (request.method !== "GET" && request.method !== "HEAD") {
    response.writeHead(405, { ...headers, Allow: "GET, HEAD" }).end();
    return;
  }

  try {
    const { pathname } = requested;
    const stripped = pathname === APP_BASE
      ? "/"
      : pathname.startsWith(`${APP_BASE}/`)
        ? pathname.slice(APP_BASE.length)
        : pathname;
    const found = await fileFor(stripped)
      ?? (pathname === APP_BASE || pathname.startsWith(`${APP_BASE}/`) || path.extname(stripped) === ""
        ? await fileFor("/index.html")
        : null);

    if (!found) {
      response.writeHead(404, headers).end("Not found");
      return;
    }

    const hashed = stripped.startsWith("/assets/");
    const ext = path.extname(found.target);
    const compressible = COMPRESSIBLE.has(ext);
    const responseHeaders = {
      ...headers,
      "Content-Type": types[ext] ?? "application/octet-stream",
      "Cache-Control": hashed ? "public, max-age=31536000, immutable" : "no-cache",
    };
    if (compressible) responseHeaders["Vary"] = "Accept-Encoding";

    if (compressible) {
      const encodings = acceptedEncodings(request.headers["accept-encoding"]);
      const precompressed = encodings.length > 0 ? await precompressedFor(found.target, encodings) : null;
      if (precompressed) {
        response.writeHead(200, {
          ...responseHeaders,
          "Content-Encoding": precompressed.encoding,
          "Content-Length": precompressed.size,
        });
        if (request.method === "HEAD") response.end();
        else createReadStream(precompressed.target).pipe(response);
        return;
      }

      if (encodings.length > 0 && found.size >= COMPRESS_MIN_BYTES && found.size <= COMPRESS_MAX_BYTES) {
        const encoding = encodings[0];
        const body = hashed
          ? await cachedCompressed(found.target, encoding)
          : await compressBuffer(await readFile(found.target), encoding, false);
        response.writeHead(200, {
          ...responseHeaders,
          "Content-Encoding": encoding,
          "Content-Length": body.length,
        });
        response.end(request.method === "HEAD" ? undefined : body);
        return;
      }
    }

    response.writeHead(200, {
      ...responseHeaders,
      "Content-Length": found.size,
    });

    if (request.method === "HEAD") response.end();
    else createReadStream(found.target).pipe(response);
  } catch {
    if (!response.headersSent) response.writeHead(400, headers).end("Bad request");
  }
}).listen(port, "0.0.0.0", () => console.log(`Phreox web: listening on ${port}`));
