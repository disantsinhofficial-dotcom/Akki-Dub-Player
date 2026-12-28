# Akki Dub Player translation service

This Cloud Run service proxies Hindi dialogue translation through Gemini without
shipping the Gemini API key in the Android app.

## Required runtime configuration

- `GEMINI_API_KEY`: injected from Google Secret Manager as a Cloud Run secret.
- `GEMINI_MODEL`: optional model override; defaults to `gemini-3.8-flash`.
- Cloud Run service identity must have only the Secret Manager accessor role on
  the specific Gemini secret and Firestore access required for rate limits.
- Firebase Admin uses the Cloud Run service identity to verify Firebase ID
  tokens and Firebase App Check tokens and to access Firestore.

## Client request

POST `/v1/translate` with:
- `Authorization: Bearer <Firebase ID token>`
- `X-Firebase-AppCheck: <App Check token>`
- JSON body matching the existing Android HTTP translation adapter.

The service returns the existing `{ "translations": { "segment-id": "Hindi" } }`
contract. It rejects invalid requests, enforces a per-user fixed-window quota
(12 requests/minute), and verifies exact translation ID coverage.

## Deployment gates

Before deployment, create/configure Firebase Authentication, Firebase App Check,
Firestore, a Google Cloud project, Cloud Run, and a Secret Manager secret.
Configure Android App Check attestation and Firebase sign-in before wiring the
app to this endpoint. Deploy only with the Gemini key injected from Secret
Manager; never place it in source, GitHub commits, Android resources, or chat.

The included quota is a baseline per-user guard. For high-volume production,
monitor Firestore transaction contention and move to a managed distributed
rate-limiting service if required. Configure Cloud Run ingress, instance
limits, budgets/alerts, and log retention before public launch.
