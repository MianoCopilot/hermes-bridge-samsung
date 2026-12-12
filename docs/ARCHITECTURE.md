# Architecture

## Boundary

The Android companion is the authority for Android framework APIs. The Python client is an unprivileged caller running in Ubuntu/PRoot. Hermes invokes the client through its skill and terminal tool.

## Request flow

1. User opens Hermes Bridge on the Samsung phone.
2. App creates or loads a random 256-bit token.
3. App starts NanoHTTPD bound to `127.0.0.1:8765`.
4. User configures the token in Ubuntu.
5. Hermes skill invokes `hermes-bridge`.
6. Client sends an authenticated HTTP request.
7. Android app returns a small JSON response.

## API v1

- `GET /v1/health`
- `GET /v1/device`
- `GET /v1/battery`

All routes require bearer authentication. No route accepts shell commands.

## Future adapter boundaries

### Shizuku
A future adapter will use the official Shizuku API and UserService model. It must check binder availability and runtime permission before each privileged capability. Only named operations are allowed; never provide a general shell proxy. ADB identity and permissions vary by Android release and Shizuku startup mode.

### Termux:API
Termux:API is a separate Android add-on exposing selected Android APIs to Termux commands. It is not automatically executable from Ubuntu/PRoot. Integration must explicitly bridge the Android/Termux boundary and verify package/signature compatibility.

### PRoot
Android app-private files and Termux executables are not automatically visible inside Ubuntu/PRoot. The localhost TCP boundary avoids assumptions about filesystem sharing. Loopback connectivity must be tested on each supported configuration.
