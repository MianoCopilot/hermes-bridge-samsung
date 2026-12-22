# S23 Live alpha 0.2.0

This branch is experimental. It extends the existing independent Apache-2.0
companion instead of replacing the user's working JomW Hermes Bridge. No source
from that MIT-licensed repository is copied. Design references:
[JomW Samsung 0.5.6](https://github.com/JomW/hermes-android-for-samsung/tree/v0.5.6-samsung)
(One UI event delivery, foreground tracking), [raulvidis 0.6.0](https://github.com/raulvidis/hermes-android)
(guarded actions, bounded capture) and
[Android MediaProjection](https://developer.android.com/media/grow/media-projection).
The app id is dev.mianocopilot.hermesbridge, distinct from com.hermesandroid.bridge,
with port 8767 instead of 8765. The established V4/Rish PTY64 setup is untouched.

## What is delivered

- Android 14+ system consent, media-projection foreground service and stop notification.
- A single 10-minute maximum session, 60-second inactivity lease, no auto revival.
- Continuous scaled ImageReader capture (long side at most 1100, samples up to
  eight per second, only changed frames and periodic refresh encoded as JPEG).
  No temporary recording file, no Base64 in the local transport, no FFmpeg/ADB.
- Latest-frame-only memory and exact frame IDs. No disk images.
- Accessibility snapshot with bounded root traversal, 150 ms event debounce,
  350 ms fallback polling. The service does not reassign serviceInfo.
- UI revision and package guards for text tap, set text, swipe, back and app launch.
  Gesture acceptance is not a completion signal. The client verifies expected UI.
- Seven Hermes tools, optional requested single-frame model vision, no credential
  access to providers. No background model calls or arbitrary Python/shell input.

This is an alpha, not yet validated on the S23 Ultra. H.264 hardware encoding,
video preview, coordinate taps, orientation continuation, native usage-stats
corroboration, and screen lock/protected-window validation on actual hardware
remain future milestones. Screen content is sensitive even if password fields
are masked; the UI heuristic is not an absolute secret filter. Choose an appropriate
screen and stop sharing before entering secrets. Android screens protected by
FLAG_SECURE remain protected. No automation of unlocking or permissions.

## Build and installation

See the [Actions page](../../actions/workflows/s23-live.yml) for the debug APK
artifact. CI uses JDK 17, Gradle 8.9 and Android SDK 35. The artifact is debug
signed; do not uninstall the existing JomW app. For future in-place upgrades,
a stable project signing key must be arranged separately.

On Android install the new APK, enable only the intended accessibility service,
open the new app, grant notification permission then choose Start Live and
authorize full-display sharing. The local token is visible on demand in the
protected activity. Never share it, take screenshots of it, or send it to a model.

Inside Ubuntu PRoot (root@localhost), after cloning branch s23-live:
```bash
cd ~/hermes-bridge-samsung
install -d -m 700 ~/.hermes/plugins/hermes-s23-live
cp -a hermes/plugins/hermes-s23-live/. ~/.hermes/plugins/hermes-s23-live/
hermes plugins enable hermes-s23-live
```
Add HERMES_S23_LIVE_TOKEN to ~/.hermes/.env with a private editor (chmod 600).
The plugin has no extra Python dependencies. Restart the managed Hermes gateway
using the existing Termux supervisor if running; open a new chat. The toolset
name is s23-live. Do not copy the token into chat.

Local terminal diagnostic (no screen content printed):
```bash
PYTHONPATH="$HOME/hermes-bridge-samsung/client/src" python3 - <<'PY'
from hermes_bridge.live import LiveClient
c = LiveClient()
st = c.status()
print("active", st.get("active"), "events", st.get("accessibility_events"))
if st.get("active"):
    a = c.observe(timeout_ms=0)
    print("UI revision", a.get("ui_revision"), "nodes", len(a.get("nodes", [])))
    s, image = c.fresh_frame(a)
    print("JPEG bytes", len(image), "dimensions", s.get("frame_width"), s.get("frame_height"))
PY
```

## Acceptance on SM-S918B / Android 17

1. Confirm installed JomW app still runs, token unchanged, port 8765 reachable.
2. Start a session locally; verify approval prompt, active notification, status.
3. In Android Settings, observe changing nodes and frame ids during scrolling.
4. Use one exact visible setting label as a harmless navigation test. Verify the
   destination; do not toggle anything. Test stale revision rejection and duplicate
   label rejection; one action at a time.
5. Compare frame rate and responsiveness; compare idle/active battery temperature
   and memory over several minutes. Values are measured on-device, not promised.
6. Stop from the notification, lock the screen, revoke accessibility, rotate, and
   allow lease expiry in separate tests. Verify no frames/actions after termination.
7. Test a new Hermes chat with the new toolset. Only send an image to the model
   if explicitly desired. Stop the session at completion.

## Next milestones

- Improve foreground verification on One UI with optional user-granted UsageStats.
- Add an optional MediaCodec H.264 path with correct codec configuration and
  decoder resynchronization, bounded queues, and no new projection per frame.
- Profile battery and backpressure before increasing resolution/framerate.
- Regression tests on device and stable APK signing. Only after these steps
  consider replacing the working Bridge or merging the development branch.
