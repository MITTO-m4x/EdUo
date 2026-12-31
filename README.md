# EdUo

An Android AI assistant with external-provider profiles, model discovery, advanced generation settings, and permission-scoped phone tools. English interface, Android 8.0+, no root.

[Releases](https://github.com/MITTO-m4x/EdUo/releases)

**Version:** 0.3.0 preview · **Owner:** [MITTO-m4x](https://github.com/MITTO-m4x)

## Start here

1. Install EdUo and open **Settings**.
2. In **Providers**, choose a provider, enter its API key, and review the HTTPS API base URL. You can save an incomplete profile and finish it later.
3. In **Models**, choose a suggested model or explicitly **Fetch models** from your configured provider, search the results, and select a model. No model-list request is made automatically.
4. Configure generation limits and optional temperature. Defaults omit temperature to improve compatibility with models that reject it.
5. Review **Agent** tool permissions and execution limits, then **Save changes**.
6. Open **Permissions** to choose a folder and enable **Device tools**. The page shows the actual persisted Android read/write grant and supports revocation.
7. Switch between **Chat**, **Permissions**, and **Settings** without losing the current chat or draft. **Stop** remains available in every tab while a task runs.

A ChatGPT/Claude application subscription is not an API key and may not include API credit. Provider model IDs, availability, costs, and tool support vary by account and model. Presets and suggested IDs are starting points, not a claim of successful live integration with every service.

## Settings sections

| Section | Controls |
|---|---|
| Providers | Provider profiles, custom endpoints, API keys, protocol notes, individual key removal |
| Models | Suggested IDs, explicit live model discovery/search, output tokens, optional temperature, network timeouts |
| Agent | File-read/write, apps, browser and device-info permissions; confirmation for reads; round/call/context limits; per-profile instructions |
| Privacy | Encrypted-key information, clear saved keys, export nonsecret saved settings |
| About | Version, supported protocols, scope and verification limits |

The application retains independent provider profiles. Blank API-key input keeps the stored key. Moving an existing key to a different API origin requires entering it again.

## Provider presets

| Profile | Adapter | Default API base |
|---|---|---|
| OpenAI | OpenAI chat completions | `https://api.openai.com/v1` |
| Claude | Anthropic Messages | `https://api.anthropic.com/v1` |
| Gemini | Native GenerateContent | `https://generativelanguage.googleapis.com/v1beta` |
| OpenRouter | OpenAI-compatible | `https://openrouter.ai/api/v1` |
| Groq | OpenAI-compatible | `https://api.groq.com/openai/v1` |
| DeepSeek | OpenAI-compatible | `https://api.deepseek.com/v1` |
| Mistral | OpenAI-compatible | `https://api.mistral.ai/v1` |
| xAI | OpenAI-compatible | `https://api.x.ai/v1` |
| Together AI | OpenAI-compatible | `https://api.together.xyz/v1` |
| Fireworks AI | OpenAI-compatible | `https://api.fireworks.ai/inference/v1` |
| Cerebras | OpenAI-compatible | `https://api.cerebras.ai/v1` |
| Perplexity | OpenAI-compatible, chat-only preset | `https://api.perplexity.ai` |
| NVIDIA | OpenAI-compatible | `https://integrate.api.nvidia.com/v1` |
| Custom OpenAI slots | OpenAI-compatible | Editable trusted HTTPS endpoint |
| Custom Claude | Anthropic Messages | Editable trusted HTTPS endpoint |
| Custom Gemini | Native GenerateContent | Editable trusted HTTPS endpoint |
| Offline demo | Fixed local commands | No provider connection |

There is no automatic fallback between providers. Each request uses the selected profile and key. A compatible server must implement the corresponding API and model capabilities; arbitrary services are not made compatible merely by entering their URL.

### Model discovery

**Fetch models** performs an authenticated read-only models-list request, not a paid chat test. OpenAI-compatible responses, Claude model lists and native Gemini model lists are normalized; results are deduplicated, bounded, and searchable. Gemini entries explicitly lacking GenerateContent support are excluded. Provider pages are limited; a large catalog may be partial. Some providers do not expose a compatible model list; enter a documented model ID manually when necessary.

Model discovery does **not** prove inference access, quota, tool compatibility, or model availability for every request. Endpoint, model, and key are editable before saving. Results from an old provider request must not overwrite another profile's selection.

## Agent and tools

Available tools: `list_files`, `read_text`, `write_text`, `create_directory`, `list_apps`, `open_app`, `open_url`, `device_info`.

- Files are restricted to the exact folder granted through Android's Storage Access Framework. No arbitrary filesystem or app-private access.
- Writes, directory creation, app launches and browser launches **always** require confirmation; optional read confirmation adds another gate without weakening mandatory ones.
- Device tools start disabled, including after changing settings. Per-category permissions filter tools before they are sent to the model and gate offline commands too.
- Output generation, execution rounds, total tool calls and conversation size are bounded and configurable. Larger limits can increase API usage; nothing runs on launch.
- File reads: UTF-8 only, maximum 128 KiB, preview up to 32,000 code points. Lists and responses are bounded. Paths cannot traverse outside the selected folder.
- Stop cancels network work and tool execution. Backgrounding EdUo ends the task. Completed actions are not automatically rolled back.
- Partial/uncertain writes and provider-renamed new files stop the task instead of being silently retried.

**Opening an app does not grant control inside it.** This preview has no root, shell, accessibility service, screenshot automation, message sending, file deletion, or control of third-party interfaces. Custom instructions do not change those tool boundaries.

## Offline demo commands

The demo is a deterministic command dispatcher, not an on-device AI model. Command prefixes ignore case; paths and content preserve their original case.

| Command | Action |
|---|---|
| `Device info` or `device` | Basic device information |
| `Apps` | List visible launcher apps |
| `Files` | List selected folder |
| `Read notes.txt` | Read a UTF-8 file |
| `Write notes.txt \| First note` | Create a file, no replacement of existing files |
| `Mkdir work` | Create a directory |
| `Open app com.android.settings` | Open a visible launcher package after confirmation |
| `Open URL https://example.com` | Open a browser after confirmation |

Writing requires the exact ` | ` separator with spaces. Android package names vary; use Apps for actual installed IDs. Agent permissions also apply in demo mode.

## Credentials and data

API keys are encrypted with AES-GCM and Android Keystore. No plaintext fallback, key logging, or application-data backup. Existing profiles and encrypted keys migrate from earlier previews. A key that cannot be decrypted is preserved and reported, not silently removed. You can remove one profile's key or clear all keys.

API requests use HTTPS with normal TLS verification and reject redirects. Only trust configured endpoints. In API mode, chat, custom instructions, tool results, and file text read by the agent are sent to the selected provider. Choose folders and instructions accordingly.

Safe settings export is explicit through Android's document picker and contains saved nonsecret configuration, not unsaved form edits, API keys, encrypted credential blobs, or selected-folder URI grants. Review any exported endpoint or custom instructions before sharing. Chat remains in memory and is not exported or persisted by this feature.

## Build

```sh
git clone https://github.com/MITTO-m4x/EdUo.git
cd EdUo
./test.sh && ./build.sh
```

Requires a JDK, Android SDK API 34, `aapt2`, `d8`, `zipalign`, `apksigner`, `zip`, and Gson 2.10.1. Scripts use installed dependencies without fetching packages. `GSON_JAR` and `ANDROID_JAR` can override discovery; `ANDROID_HOME`/`ANDROID_SDK_ROOT` are supported.

Output: `build/EdUo-preview.apk`. A local development key is generated in ignored `.signing`; it is never included in Git or source assets. The visible identity and Java namespace are EdUo. The Android application ID and storage/key identifiers remain stable for compatibility with installed previews and saved credentials. Android Studio/Gradle can use `gradle :app:assembleDebug`; the Termux script is the tested path.

Tests use local fixtures. Live provider requests, Android Keystore, folder-picker grants, and interactive device behavior require device/account testing.
