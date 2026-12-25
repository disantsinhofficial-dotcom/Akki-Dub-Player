# Dialogue translation HTTP API

Akki Dub Player provides an optional HTTPS adapter for a separately deployed
translation service. It does not include a hosted provider, API key, or vendor
account. The user or operator must configure a trusted endpoint and credentials.

## Request

The app sends one JSON POST request:

```json
{
  "source_language_tag": "en-US",
  "target_language_tag": "hi-IN",
  "segments": [
    { "id": "segment-0", "text": "We should leave now." }
  ]
}
```

Header: `Authorization: Bearer <token>`

## Successful response

Return a JSON object containing a translations object. Every input segment ID
must be present exactly once, with a non-empty translated string. The existing
translation pipeline verifies exact ID coverage and rejects missing, extra, or
blank translations.

```json
{
  "translations": {
    "segment-0": "हमें अभी निकलना चाहिए।"
  }
}
```

## Security and deployment

- The endpoint must use HTTPS; credentials are provided at runtime and are not
  persisted or logged by this adapter.
- Return a non-2xx status for authentication, quota, or processing failures.
- Protect the service with authentication, rate limits, request-size limits,
  and appropriate data-retention controls.
- Obtain user consent before uploading dialogue text. Do not upload content the
  user is not authorized to process.
- This adapter is a transport integration, not a bundled AI translation model.
  A compatible service and credentials must be configured separately.
