# Perazim API Cloudflare Worker

This Worker forwards the Android app's `/api/*` and `/uploads/*` requests over
the existing `PERAZIM_API` VPC binding to the Fedora API at `127.0.0.1:3000`.
Cloudflare serves the existing stable `perazim-api.perazim-mission.workers.dev`
origin over HTTPS; the Fedora host needs only its outbound named Tunnel.

The Worker strips caller-supplied forwarding headers, sets the client address
from Cloudflare's `cf-connecting-ip`, disables response caching, and returns a
generic 502 if the Fedora origin cannot be reached. The API listener is loopback
only. The Fedora service must set `TRUST_PROXY_HOPS=1` so login and global rate
limits see the actual edge client address through this single trusted hop.

`POST /api/auth/register` is intentionally closed at the edge until both an
owner-approved published privacy notice and server-enforced invite admission
are in place. The server independently refuses registration while its current
notice is unavailable. Existing account sign-in is not blocked by this rule.

The production VPC service id in `wrangler.jsonc` targets only HTTP
`127.0.0.1:3000` on the existing `perazim-vpc-fedora` Tunnel. It does not expose
PostgreSQL or the filesystem directly. The app API requests still pass through
Cloudflare, which can process request/response data in transit; this route is
not a legal/privacy approval and does not make an unapproved notice publishable.

The currently running Fedora API is attached to the pilot database. Do not use
real member requests for diagnostics. Verify the route using `/api/health`,
then have an authorized account owner perform sign-in on their device.

## Live connection verification (2026-12-07)

- The existing `perazim-api.perazim-mission.workers.dev` origin returned the
  Fedora API's Perazim health JSON at `/api/health`; the loopback listener at
  `127.0.0.1:3000` returned the same health schema.
- Installed Infinix X689C app v77 / 2.2.3 was pointed at that HTTPS origin.
  The app's own connection check reported the server healthy while phone Wi-Fi
  was temporarily off and mobile data was on. Wi-Fi was restored afterwards.
- The `perazim-api` and `perazim-cloudflared-vpc` user services are enabled;
  user lingering is enabled. The API listener is loopback-only at
  `127.0.0.1:3000`; the outbound Cloudflare Tunnel is running.
- `/api/auth/register` remains closed at the Worker until invitation admission
  and a published approved privacy notice are in place. The current notice
  endpoint still reports the published document unavailable. No notice was
  published, no new account was created, and member data was not inspected.
- End-to-end account sign-in has not yet been verified: the server switch signs
  the app out, and the account owner must enter the existing credentials
  privately on the phone. The API connection is working; this does not clear
  the separate public-release/privacy gates.
