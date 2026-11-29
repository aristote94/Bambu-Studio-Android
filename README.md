# Bambu Studio Android

Unofficial experimental Android ARM64 launcher for Bambu Studio. Not affiliated with Bambu Lab.

## v0.1
Native Compose diagnostics and runtime inventory only. No Linux runtime, X11 server, slicer or printer communication is bundled yet.

Build with JDK 17, Android SDK 35 and Gradle 8.9: `gradle :app:assembleDebug`. Open in Android Studio or use the CI workflow if available.

Next: validate PRoot and Ubuntu ARM64, then X11/Mesa, slicing and P2S networking. Never commit printer credentials. Third-party components require license review before redistribution.
