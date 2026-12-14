# Akki Dub Player

An Android video player focused on Hindi AI dubbing for authorized local and online video sources.

## Development

Active development takes place on the `develop` branch. The `main` branch is kept as a minimal repository bootstrap until the first stable release.

## Planned stack

- Android: Kotlin, Jetpack Compose, AndroidX Media3
- Dubbing pipeline: speech recognition, speaker diarization, translation, Hindi text-to-speech, audio synchronization
- Modes: cloud-assisted processing and device-dependent offline support

## Scope and limitations

Online playback is limited to sources the app is authorized and technically able to access. DRM-protected services are not bypassed. Offline dubbing quality and availability depend on device resources and supported models.
