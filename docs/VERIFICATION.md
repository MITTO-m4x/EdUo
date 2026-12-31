# Madar v0.1.1 verification

## Automated checks

Run `./test.sh` for local JVM checks without API credentials or device-side tool execution.

Version 0.1.1 was rebuilt from the repository on 2026-12-31. All **250 checks passed**:

| Test | Checks |
|---|---:|
| AgentSessionTest | 24 |
| AiClientTest | 49 |
| ConfigTest | 21 |
| EnglishTextTest | 69 |
| PathRulesTest | 42 |
| ToolSchemaTest | 45 |
| **Total** | **250** |

APK resource/Java/DEX build, v2/v3 signature verification, and ZIP alignment also passed. The APK reports the English label **Madar**, versionName `0.1.1`, and versionCode `2`. The signing certificate matches v0.1.0.

Coverage includes:

- Full tool-batch validation before executing an action, unknown tools, and disabled-tool behavior.
- Case-insensitive English demo instructions and cancellation.
- Relative SAF path validation, traversal and absolute-path rejection, Unicode handling, and size limits.
- HTTPS provider configuration and credential input validation.
- OpenAI, Claude, and Gemini request/response conversion, multiple tool results, opaque signature preservation, and truncated-response rejection.
- Confirmation requirements, schema validity, and proposed-write descriptions.
- English application text, left-to-right layout, app locale, application label, repository links, and version alignment.

## Build and package

- Android 8.0+; minSdk 26, targetSdk 34; Java 8.
- `./test.sh && ./build.sh` on Termux using locally available SDK 34, Gson 2.10.1, and Android build tools.
- aapt2 resource compilation/linking, Java compilation, DEX generation, ZIP alignment, and APK signing.
- Verification commands: `apksigner verify --verbose build/Madar-preview.apk` and `zipalign -c -p 4 build/Madar-preview.apk`.
- App label **Madar**, package `app.madar.phone`, versionName `0.1.1`, versionCode `2`.
- Same development signing certificate as v0.1.0. Signing keys are excluded from Git and source assets.
- Release assets include `SHA256SUMS.txt`; the uploaded GitHub asset digests are checked against local files and Downloads copies.

## Runtime checks not performed

**No live API request or interactive phone UI test has been performed.** Protocol tests use local fixtures, not model responses from an authenticated account. Model IDs are editable and availability depends on the provider/account.

Android Keystore, the system folder picker, actual SAF reads/writes, app launches, and locale behavior on a running phone still require installation and device testing. Build success and JVM checks do not establish that those runtime tests passed.

## First-install smoke test

1. Install and launch Madar. Check that the launcher label, interface, dialogs, and layout are English and left-to-right.
2. Device tools must start disabled. Send `Apps`; no tool should run.
3. Enable Device tools in Offline demo, then try `Device info` and `Apps`.
4. Select a test folder, send `Files`, and read a UTF-8 text file with `Read notes.txt`.
5. Send `Write new.txt | Test content` and decline. No file should be created. Repeat, approve, and verify the contents externally.
6. Test an absolute path and `../`; both must be rejected. Existing files must not be overwritten in demo mode.
7. Try Stop and backgrounding while awaiting approval or an API response.
8. Approve an app launch. The task must end after handoff; Madar must not claim control inside the app.
9. Add your API key and test the selected provider, first without device tools and then with a small, nonprivate tool task.
10. Install over v0.1.0 and verify that the update is accepted and saved settings remain accessible.
