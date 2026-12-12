# Security Policy

The MVP supports authenticated, read-only requests to a loopback HTTP server.

Report vulnerabilities privately through GitHub Security Advisories if enabled. Do not publish exploitable details in public issues.

Security invariants:
- Bind only to `127.0.0.1`.
- Require a high-entropy bearer token on every API route.
- Never add a generic shell, file-read, SQL, or reflection endpoint.
- Do not log bearer tokens.
- Privileged operations must be separately permissioned, narrowly allowlisted, and user-confirmed.
- Never expose the bridge to LAN/WAN or through tunnels by default.

Known limitations: server runs while the Android activity is open; transport is plain HTTP over loopback; no independent security audit has been performed.
