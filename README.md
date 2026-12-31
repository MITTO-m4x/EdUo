# Madar

An Android AI assistant with an English interface, multiple API providers, and permission-scoped phone tools.

[Download APK](https://github.com/MITTO-m4x/Madar/releases/download/v0.1.1/Madar-v0.1.1.apk) · [Releases](https://github.com/MITTO-m4x/Madar/releases) · [Release source](https://github.com/MITTO-m4x/Madar/releases/download/v0.1.1/Madar-v0.1.1-source.zip)

**Version:** 0.1.1 preview · **Android:** 8.0 or newer · **Owner:** [MITTO-m4x](https://github.com/MITTO-m4x)

## Get started

1. Install the APK and open **Madar**. The interface uses English and a left-to-right layout, independently of the phone's language.
2. The default **Offline demo** uses fixed commands, not an on-device AI model. Enable **Device tools**, then try `Device info` or `Apps`.
3. For file operations, tap **Folder**, select a test folder using Android's folder picker, and send `Files` or `Read notes.txt`.
4. For AI chat, open **Settings**, choose OpenAI, Claude, Gemini, or an OpenAI-compatible provider, and enter your API key and an available model ID.
5. Enable Device tools again after changing providers. In API mode, chat and tool results, including files the agent reads, are sent to the selected provider.

A ChatGPT or Claude app subscription is not an API key and does not necessarily include API credit. Default model IDs are editable suggestions, not a live availability check.

## Offline demo commands

Commands are case-insensitive. File paths and written content keep their original case.

| Command | Result |
|---|---|
| `Device info` or `device` | Basic model, Android, locale, and battery information |
| `Apps` | List visible applications with launcher activities |
| `Files` | List the selected folder |
| `Read notes.txt` | Read a UTF-8 text file from the selected folder |
| `Write notes.txt \| First note` | Create a text file; does not replace existing files in demo mode |
| `Mkdir work` | Create a child directory |
| `Open app com.android.settings` | Open a visible launcher application after confirmation |
| `Open URL https://example.com` | Open a browser after confirmation |

Use the exact ` | ` separator, with a space on each side, when writing a file. Installed package names differ by device; use `Apps` to find an actual package name. These demo commands run locally; they are not general-purpose natural-language understanding.

## Available tools

- List, read, and write text files, and create directories **only inside the folder selected through Android's Storage Access Framework**.
- List visible launcher apps, open an app, open an HTTPS link in an external browser, and read basic device information.
- Confirm every write, directory creation, app launch, and browser launch. The confirmation shows the target and full proposed file content.
- Device tools start disabled. A visible Stop button cancels ongoing work; moving Madar to the background also stops the task.
- File reads are limited to 128 KiB with a maximum 32,000-character preview. Directory listings are bounded. Absolute paths, traversal, and binary content are rejected.
- Agent tasks are limited to 10 rounds and 24 tool calls. Completed changes are not automatically reversed when a task stops.
- If a document provider changes a new file's name or a write has an uncertain outcome, Madar reports a partial result and stops instead of retrying automatically.

**Opening an app is not controlling its interface.** This preview does not press buttons, read other apps' private data, run shell commands, request root, or use an accessibility service. It does not delete files or messages. Chat stays in memory; there is no chat database or response streaming.

## Providers and credentials

Supported adapters: OpenAI Chat Completions, Anthropic Messages, native Gemini GenerateContent, and OpenAI-compatible HTTPS endpoints. AI replies default to English; another response language can be explicitly requested. Tool support depends on the selected model/server.

API keys are encrypted with AES-GCM using Android Keystore. There is no plaintext fallback or application-data backup. An unreadable saved key is preserved and reported; entering a replacement is explicit. Leaving the key field empty keeps the saved key. **Clear all saved API keys** removes credentials, not provider accounts.

API traffic requires HTTPS with normal certificate and hostname validation. Redirects are rejected. Changing the API origin requires re-entering the key rather than silently sending an existing key to a different host. Only use endpoints you trust.

In API mode, enabling tools permits relevant tool results and file content to be included in provider requests. Choose an appropriate folder and avoid private data you do not want sent to the provider.

## Build on Termux

```sh
git clone https://github.com/MITTO-m4x/Madar.git
cd Madar
./test.sh && ./build.sh
```

Requirements: a Java JDK, Android SDK API 34, `aapt2`, `d8`, `zipalign`, `apksigner`, `zip`, and Gson 2.10.1. The scripts use locally installed dependencies; they do not download packages. Gson is discovered in the Gradle cache or through `GSON_JAR`; set `ANDROID_JAR` to override the SDK platform jar. `ANDROID_HOME` and `ANDROID_SDK_ROOT` are supported.

Build output: `build/Madar-preview.apk`. The script creates a local development signing key under the ignored `.signing` directory. Keys are never included in Git or release source archives. The published preview uses a development certificate, not a store signing key.

For a standard Android Studio/Gradle environment, `gradle :app:assembleDebug` is an alternative; the Termux script is the build path tested here.

## Verification and limits

See [verification](docs/VERIFICATION.md) and [release notes](docs/RELEASE_NOTES.md). JVM tests check protocol adapters, tool schemas, settings, path validation, and English application text without calling a live API or performing Android file operations.

**Live provider requests, Android Keystore behavior, SAF operations, and interactive UI execution still require testing on the device.** A successful build and passing JVM tests are not a claim that those runtime checks were performed.

## Updating

Version 0.1.1 keeps the original application ID and preview signing certificate, and increases the Android version code. Install it over the earlier preview to retain existing application settings. Historical release artifacts remain available; use the latest version for the English interface.
