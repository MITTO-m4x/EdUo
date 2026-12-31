# Madar v0.1.1 — English preview

## Changes

- The application, project, and GitHub repository are now consistently named **Madar**.
- English interface, settings, approval dialogs, task statuses, errors, and offline demo instructions.
- English app locale and left-to-right layout, including on phones using another system language.
- English, case-insensitive demo commands; file paths and content retain their original case.
- AI replies default to English unless a different response language is explicitly requested.
- English README, verification guide, and release notes, with updated repository links.
- Android version code increased to 2. The application ID and preview signing certificate are unchanged so this APK can update the previous preview.

## Downloads

- `Madar-v0.1.1.apk`: Android application, Android 8.0 or newer.
- `Madar-v0.1.1-source.zip`: Madar project source and build instructions only; no signing credentials or unrelated legacy repository files.
- `SHA256SUMS.txt`: SHA-256 checksums for the APK and source archive.

## Getting started

Install Madar, enable Device tools, and try `Device info`, `Apps`, or `Files`. Select a folder before using file tools. For AI chat, configure a provider and a valid API key in Settings. A normal chat-app subscription does not replace an API key.

## Scope and verification

**250 automated checks passed.** The APK was rebuilt and signature/alignment checked locally; JVM tests cover adapters, settings, paths, tool schemas, and English application text. See [verification](https://github.com/MITTO-m4x/Madar/blob/main/docs/VERIFICATION.md).

Live API calls and interactive device execution have not been tested. In API mode, tool results and the contents of files read by the agent are sent to the selected provider. File access is restricted to the selected Android folder. Writes and external launches require confirmation.

This preview can open applications but **does not control their interfaces**. No root, shell, accessibility service, or access to app-private files. It uses a local development signing certificate and is not a store release.
