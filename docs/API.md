# HTTP API v1

Base URL: `http://127.0.0.1:8765`

Every request requires:

```http
Authorization: Bearer <local-token>
Accept: application/json
```

## GET /v1/health

```json
{"ok":true,"service":"hermes-bridge-samsung","api_version":"1"}
```

## GET /v1/device

Returns manufacturer, model, device codename, Android release, and SDK integer.

## GET /v1/battery

Returns battery percentage, charging state, temperature in Celsius, and Android battery health. Unavailable values may be null.

## Errors

- `401` invalid or missing token
- `404` unknown route
- `405` unsupported method
- `500` internal error

Do not expose this service beyond loopback.
