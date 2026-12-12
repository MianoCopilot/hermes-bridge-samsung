# Python client

Install inside Ubuntu/PRoot:

```bash
python3 -m venv .venv
. .venv/bin/activate
pip install -e .
export HERMES_BRIDGE_URL=http://127.0.0.1:8765
export HERMES_BRIDGE_TOKEN='token-from-android-app'
hermes-bridge health
```
