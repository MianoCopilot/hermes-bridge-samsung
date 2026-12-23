# Samsung Hermes Bridge 0.5.7-live.1 • update to JomW 0.5.6

This directory contains a source patch against [JomW v0.5.6-samsung](https://github.com/JomW/hermes-android-for-samsung/tree/a8de493e1437216178609d78224d1bde5563fecf). It updates the existing Hermes Bridge application (com.hermesandroid.bridge, versionCode 11) and the existing hermes-android plugin (0.4.2). The experimental standalone project elsewhere in this repository is unrelated to the update build. Use only this directory and the JomW update workflow.

## Build from the repository root

Use JDK 17, Android SDK 36, Build Tools 35.0.0, Python 3.11+ and a clean work directory.

```bash
git clone --no-checkout https://github.com/JomW/hermes-android-for-samsung.git upstream
git -C upstream checkout --detach a8de493e1437216178609d78224d1bde5563fecf
git -C upstream apply --check ../jomw-update/jomw-0.5.6-to-0.5.7-live.patch
git -C upstream apply ../jomw-update/jomw-0.5.6-to-0.5.7-live.patch
cd upstream
python3 -m venv .venv
.venv/bin/python -m pip install -r requirements.txt pytest pytest-mock responses
.venv/bin/python -m pytest -q tests
cd hermes-android-bridge
./gradlew --no-daemon :app:testReleaseUnitTest :app:assembleRelease
```

Release output is **unsigned**. Do not uninstall the existing app. An in-place update must be signed by the holder of the original compatible signing key. Never upload keystores or credentials to this repository. The certificate SHA-256 observed on the JomW v0.5.6-samsung release APK was `805364ab47e046319bd16e3d90efce8a7ac2b69bdbe7b1a05e4e643416fddb1a`. Check the signer against the actual installed build before distribution.

## Behavior

Live starts only after the user presses the new button and approves Android screen capture. A foreground notification exposes Stop. The existing 8765 listener and pairing settings are retained. The new /v1/live routes require authenticated IPv4 loopback, with no relay command forwarding. Existing legacy HTTP endpoints still use the upstream listener configuration. Keep the device on a trusted network. Live samples up to 8 times per second, retains one downsized JPEG in memory, and uses an accessibility snapshot with package and UI revision checks. End sharing before viewing sensitive content. Filters are best effort. The lease is 60 seconds, with a hard cap of 10 minutes per session. This is not a continuous video feed to a model.

The plugin keeps the existing toolset. On 0.5.6 use android_watch_change for an explicit bounded UI-change check. Native Live needs the updated app. Model vision is off by default. UI text returned to a model may contain personal data. See the updated plugin skill for details. Android device acceptance testing is pending.

Original sources MIT. Live portions adapted from MianoCopilot/hermes-bridge-samsung 8a84bee5c76483f5d17e3ce0e70f3fd37bd518ff under Apache-2.0. Both licenses are included.
