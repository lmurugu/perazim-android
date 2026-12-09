const API_ORIGIN = "http://127.0.0.1:3000";
const ALLOWED_METHODS = new Set(["GET", "HEAD", "POST", "PUT", "PATCH", "DELETE"]);
const HOP_BY_HOP_HEADERS = [
  "connection",
  "keep-alive",
  "proxy-authenticate",
  "proxy-authorization",
  "te",
  "trailer",
  "transfer-encoding",
  "upgrade",
];

function json(payload, status, extraHeaders = {}) {
  return new Response(JSON.stringify(payload), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "private, no-store",
      "x-content-type-options": "nosniff",
      "referrer-policy": "no-referrer",
      "x-robots-tag": "noindex, nofollow",
      ...extraHeaders,
    },
  });
}

function canonicalPath(pathname) {
  let path;
  try {
    path = decodeURIComponent(pathname);
  } catch (_) {
    return null;
  }
  if (path.includes("\\") || path.includes("\0")) return null;
  if (!path.startsWith("/api/") && !path.startsWith("/uploads/")) return null;
  return path;
}

function proxyHeaders(request, clientIp) {
  const headers = new Headers(request.headers);
  for (const name of HOP_BY_HOP_HEADERS) headers.delete(name);
  for (const name of [
    "host",
    "content-length",
    "x-forwarded-for",
    "x-forwarded-host",
    "x-forwarded-proto",
    "x-real-ip",
  ]) {
    headers.delete(name);
  }

  // Cloudflare supplies this edge address; never trust a caller-supplied
  // X-Forwarded-For value. The Fedora API trusts exactly this one proxy hop.
  if (clientIp) headers.set("x-forwarded-for", clientIp);
  headers.set("x-forwarded-proto", "https");
  headers.set("cache-control", "no-store");
  return headers;
}

function responseHeaders(upstream) {
  const headers = new Headers(upstream.headers);
  for (const name of HOP_BY_HOP_HEADERS) headers.delete(name);
  headers.delete("content-length");
  headers.set("cache-control", "private, no-store");
  headers.set("x-content-type-options", "nosniff");
  headers.set("referrer-policy", "no-referrer");
  headers.set("x-robots-tag", "noindex, nofollow");
  return headers;
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const path = canonicalPath(url.pathname);
    if (!path) return json({ error: "Not found" }, 404);
    if (!ALLOWED_METHODS.has(request.method)) {
      return json({ error: "Method not allowed" }, 405, { allow: [...ALLOWED_METHODS].join(", ") });
    }

    // Fail closed until the owner-approved notice and the invite-only admission
    // flow are both live. The local API independently refuses registration
    // while its production privacy notice is unavailable.
    if (path === "/api/auth/register") {
      return json({ error: "Registration is temporarily unavailable until the privacy notice and invitation process are ready." }, 503);
    }

    if (!env.PERAZIM_API) return json({ error: "API connection unavailable" }, 503);

    const target = new URL(API_ORIGIN);
    target.pathname = path;
    target.search = url.search;
    const headers = proxyHeaders(request, request.headers.get("cf-connecting-ip"));
    const body = request.method === "GET" || request.method === "HEAD" ? undefined : request.body;

    try {
      const upstreamRequest = new Request(target, {
        method: request.method,
        headers,
        body,
        redirect: "manual",
      });
      const upstream = await env.PERAZIM_API.fetch(upstreamRequest);
      return new Response(upstream.body, {
        status: upstream.status,
        statusText: upstream.statusText,
        headers: responseHeaders(upstream),
      });
    } catch (_) {
      return json({ error: "Perazim server is temporarily unavailable" }, 502);
    }
  },
};
