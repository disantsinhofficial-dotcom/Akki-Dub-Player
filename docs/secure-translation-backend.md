# Secure Gemini translation backend plan

## Current state

The repository contains a Node.js/TypeScript translation service under
`backend/translation-service`. Its Cloud Run container verifies Firebase ID
tokens and Firebase App Check tokens, applies a Firestore-backed per-user quota,
bounds request and provider-response sizes, and validates complete translation
coverage and successful provider completion.

The backend source is implemented but **not deployed**. Firebase Authentication,
Firebase App Check, Firestore, Cloud Run, Secret Manager, and a live Gemini
endpoint still require project configuration and deployment smoke tests. The
default provider model is `gemini-3.8-flash`, listed as a stable model in the
current Gemini model catalogue.

The Android project has a provider-neutral `DialogueTranslationEngine`
contract, an HTTPS `HttpDialogueTranslationEngine` transport, Firebase
anonymous-authentication/App Check token providers, and debug/release App Check
provider bootstraps. The existing engine factory obtains fresh tokens for
each request. Firebase project configuration (`app/google-services.json`) and
the hosted HTTPS endpoint remain per-project setup steps; the app does not
ship either a Gemini API key or a production service URL. The direct
`GeminiDialogueTranslationEngine` is a development adapter and must not be
selected in production because it requires a Gemini credential on the device.

## Recommended production topology

1. Android app authenticates the user with Firebase Authentication.
2. Android obtains a short-lived Firebase ID token and an App Check token.
3. Android calls an HTTPS Cloud Run translation endpoint using those tokens.
4. Cloud Run verifies the Firebase ID token and App Check token before
   processing any dialogue.
5. Cloud Run reads the Gemini API key from Google Secret Manager using its
   service identity. The key is never returned to the Android client.
6. The service validates request size, language tags, segment count, unique
   IDs, and text lengths; applies per-user quotas and concurrency limits; then
   calls the Gemini Developer API.
7. The service validates exact segment-ID coverage and non-empty translations
   before returning the existing app contract:
   `{ "translations": { "segment-0": "..." } }`.

## Security requirements before deployment

- HTTPS only; reject unauthenticated and invalid App Check requests.
- Never accept a Gemini API key from the Android request.
- Never log authorization headers, API keys, full dialogue text, or provider
  error bodies that may contain sensitive data.
- Store the Gemini key only in Secret Manager; grant access only to the
  Cloud Run service account.
- Enforce per-user quotas, request-body limits, bounded timeouts, and
  concurrency limits. Use a shared quota store or a managed rate-limiting
  layer; an in-memory counter alone is not sufficient across Cloud Run
  instances.
- Return generic client errors and keep provider diagnostics in redacted
  server logs.
- Set a short, documented retention policy. Obtain user consent before
  uploading movie dialogue and process only content the user is authorized
  to use.
- Do not enable production app wiring until authentication, App Check,
  quota enforcement, secret access, and deployment smoke tests are verified.

## Rollout sequence

1. Create or select a Google Cloud project and configure billing/quotas as
   required by the chosen Google services.
2. Register the Android application with Firebase Authentication and App
   Check; configure supported app attestation for release builds.
3. Deploy the Cloud Run service with Secret Manager access and a restricted
   service identity.
4. Verify rejected unauthenticated requests, rejected invalid App Check
   requests, quota enforcement, key redaction, and successful Hindi
   translation using non-sensitive test dialogue.
5. Connect Firebase Authentication and App Check token providers to the
   existing `HttpDialogueTranslationEngine`, configure its HTTPS endpoint, and
   verify the full request flow. Never ship the direct Gemini key adapter.
6. Run device tests and confirm the key cannot be extracted from the APK.

## Current limitation

This document is an implementation and deployment contract, not a claim that
Cloud Run, Firebase, Secret Manager, or a live Gemini endpoint has already
been configured. No API key or other secret belongs in this repository or
this chat.
