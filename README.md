> Inference supported by [bf16.ai](https://bf16.ai) (1M-context uncensored LLM API · Zero Data Retention)

# Hermes Bridge Samsung

**S23 Live alpha development branch.** See [S23 Live implementation, build, and on-device test plan](docs/S23-LIVE.md). Local port 8767, independent test app. The original read-only MVP details below describe main.

[![License: Apache-2.0](https://img.shields.io/badge/License-Apache--2.0-blue.svg)](LICENSE) [![Python tests](https://github.com/MianoCopilot/hermes-bridge-samsung/actions/workflows/python-tests.yml/badge.svg)](https://github.com/MianoCopilot/hermes-bridge-samsung/actions/workflows/python-tests.yml)

Independent, local-first Android companion bridge for Hermes Agent on Samsung devices.

**Status: v0.1.0 early MVP scaffold.** This repository contains a native Android loopback HTTP server, bearer-token authentication, read-only device/battery endpoints, a Python client/CLI, a Hermes skill, and documentation. Shizuku privileged actions, Termux:API audio, notifications, and WebSocket events are roadmap items, not implemented features.

## Project website

Project homepage source: [`site/index.html`](site/index.html). Enable GitHub Pages in **Settings → Pages → Build and deployment → Source: GitHub Actions** to publish it. The live URL will be `https://mianocopilot.github.io/hermes-bridge-samsung/` after the first successful deployment.

## Goals

- Keep Hermes Agent inside Ubuntu under Termux `proot-distro`.
- Keep Android framework access in a native Android companion app.
- Connect the Ubuntu client to Android over `127.0.0.1`.
- Start with a narrow read-only API; never expose arbitrary shell execution.
- Add Shizuku and Termux adapters only with explicit permissions and tests.

## Architecture

```text
Samsung Android
  Hermes Bridge Companion
    ├── HTTP API on 127.0.0.1:8765
    ├── Bearer token authentication
    └── Read-only device and battery endpoints
             │ localhost HTTP
             ▼
Termux → proot-distro → Ubuntu
  Python SDK / CLI → Hermes Agent → samsung-bridge skill
```

## Build Android app

Open `android/` in Android Studio (JDK 17, Android SDK 35), or run:

```bash
cd android
./gradlew assembleDebug
```

Install the APK, open **Hermes Bridge**, and press **Start local bridge**. Keep the activity open for this MVP. Copy the displayed token into Ubuntu; never commit or share it.

## Install Python client inside Ubuntu/PRoot

```bash
cd client
python3 -m venv .venv
. .venv/bin/activate
pip install -e .
export HERMES_BRIDGE_URL=http://127.0.0.1:8765
export HERMES_BRIDGE_TOKEN='PASTE_LOCAL_TOKEN'
hermes-bridge health
hermes-bridge device
hermes-bridge battery
```

The Python client requires Python 3.11+ and has no runtime dependencies.

## Current API

| Method | Path | Purpose |
|---|---|---|
| GET | `/v1/health` | Bridge status |
| GET | `/v1/device` | Manufacturer, model, Android release, SDK |
| GET | `/v1/battery` | Charge level, charging state, temperature |

All routes require `Authorization: Bearer <token>`.

## Security

- Server binds only to `127.0.0.1`; do not change this to `0.0.0.0`.
- Every route requires a random 256-bit bearer token.
- API is read-only and allowlisted.
- No arbitrary command execution, file browsing, SMS, contacts, or settings mutation.
- MVP uses HTTP over loopback and has not undergone independent security review.
- Do not expose it through Wi-Fi, port forwarding, tunnels, or the public internet.

## PRoot note

Android app-private files and Termux executables are not automatically available inside Ubuntu/PRoot. The bridge therefore uses a localhost TCP boundary instead of assuming Ubuntu can execute Termux binaries. Loopback connectivity must be validated on the target device and PRoot configuration.

## Roadmap

### v0.1 — Local read-only bridge
- [x] Android loopback server and token auth
- [x] Device and battery endpoints
- [x] Python SDK and CLI
- [x] Hermes skill and documentation
- [ ] Validate build and runtime on Galaxy S23 Ultra / Android 17 / One UI 9
- [ ] Verify localhost reachability from Ubuntu PRoot

### v0.2 — Shizuku adapter
- [ ] Binder availability and permission diagnostics
- [ ] Explicit allowlisted operations through Shizuku UserService
- [ ] Per-action confirmation and audit log
- [ ] No generic shell endpoint

### v0.3 — Termux and voice
- [ ] Termux:API adapter with explicit Android/Termux boundary
- [ ] STT/TTS routing without browser launch
- [ ] Capability discovery

### v0.4 — Events and UX
- [ ] WebSocket event stream
- [ ] Connection and audit panel
- [ ] Foreground-service mode with persistent notification

### v1.0 — Stable release
- [ ] CI, API compatibility policy, threat model, security review
- [ ] Public documentation site and release process

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md), [SECURITY.md](SECURITY.md), and [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## License

Licensed under the [Apache License, Version 2.0](LICENSE).

Hermes Bridge Samsung is independent and is not affiliated with Samsung, Nous Research, Hermes Agent, Shizuku, or Termux.
