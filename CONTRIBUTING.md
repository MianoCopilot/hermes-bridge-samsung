# Contributing

- Keep Hermes Agent inside Ubuntu/PRoot; do not move it into native Termux.
- Keep Android platform APIs in the native companion.
- Keep the bridge loopback-only by default.
- Prefer narrow, named capabilities over arbitrary shell execution.
- Every privileged action requires a documented permission model, tests, and an audit trail.
- Never commit tokens, signing keys, personal data, or sensitive device logs.
- Add tests and update API docs/changelog for behavior changes.
- State the Android versions and Samsung devices actually tested.
