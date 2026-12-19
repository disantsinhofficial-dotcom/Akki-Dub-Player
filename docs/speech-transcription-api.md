# Speech transcription HTTP API

Akki Dub Player includes an optional cloud speech-recognition adapter. It does
not ship with a hosted service, API key, or vendor account. Configure a trusted
HTTPS endpoint and obtain credentials separately before enabling cloud mode.

## Request

The app sends one POST request per planned audio chunk using multipart/form-data:

| Part | Meaning |
| --- | --- |
| audio_file | Original extracted audio file, currently M4A |
| language_tag | Source language, normally en-US |
| chunk_start_ms | Chunk start on the movie timeline |
| chunk_end_ms | Chunk end on the movie timeline |

Header: Authorization: Bearer token

The endpoint must use HTTPS. The app does not log or persist the token.

## Successful response

Return JSON in this shape. Segment timestamps are relative to the uploaded
chunk, in milliseconds, not absolute movie timestamps.

```json
{
  "detected_language_tag": "en-US",
  "segments": [
    {
      "start_ms": 1200,
      "end_ms": 2480,
      "text": "We should leave now.",
      "confidence": 0.97
    }
  ]
}
```

detected_language_tag and confidence may be null. Unknown JSON fields are
ignored. Segments with missing text/timestamps, invalid bounds, or confidence
outside 0..1 are rejected.

## Errors and deployment notes

- Return a non-2xx status for authentication, quota, or processing failures.
  The client exposes the HTTP status and a short response excerpt.
- Enforce upload size, request rate, and processing time limits on the server.
- Do not expose provider secrets in the Android app or repository.
- Obtain user consent before uploading movie audio. Use only media the user is
  authorized to process; respect DRM and source-service terms.
- Cloud transcription requires network access and a separately deployed
  compatible backend. No cloud provider is bundled or automatically configured.
- Offline recognition remains a separate provider implementation and model
  distribution decision; this adapter does not claim offline speech recognition.