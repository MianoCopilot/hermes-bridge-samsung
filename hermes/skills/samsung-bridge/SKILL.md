---
name: samsung-bridge
description: Read basic Samsung Android device and battery status through the local Hermes Bridge companion app.
---

# Samsung Bridge

Use this skill only when the user asks about basic status of the connected Samsung phone.

## Preconditions

- Hermes Bridge companion app is open on Android.
- Local bridge is running at `http://127.0.0.1:8765`.
- `HERMES_BRIDGE_TOKEN` is configured inside Ubuntu/PRoot.
- `hermes-bridge` is installed in the active Python environment.

## Supported read-only commands

```bash
hermes-bridge health
hermes-bridge device
hermes-bridge battery
```

Summarize returned JSON. If the bridge is unavailable, explain that it is unavailable rather than guessing.

## Safety

- Never ask the user to paste the bearer token into chat.
- Never expose the bridge on LAN/WAN or create a tunnel.
- Do not invent unsupported capabilities.
- Do not attempt arbitrary shell execution, app installation, message sending, contact access, file access, or settings changes.
- Any future privileged action requires an explicit user request and a separate permission/confirmation flow.
