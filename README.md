<div align="center">

<img src="https://img.shields.io/badge/EdUo-AI%20Agent-8A2BE2?style=for-the-badge&logo=android&logoColor=white" alt="EdUo">

# ✦ EdUo

**Your Intelligent AI Agent.**

More than an assistant. A smarter way to control your digital world.

<br>

<a href="https://github.com/MITTO-m4x/EdUo/releases">
  <img src="https://img.shields.io/badge/DOWNLOAD-LATEST%20RELEASE-8A2BE2?style=for-the-badge&logo=android&logoColor=white" alt="Download">
</a>
<a href="https://github.com/MITTO-m4x/EdUo/issues">
  <img src="https://img.shields.io/badge/SUPPORT-GET%20HELP-24292F?style=for-the-badge&logo=github&logoColor=white" alt="Support">
</a>

<br><br>

<img src="https://img.shields.io/badge/PLATFORM-ANDROID-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android">
<img src="https://img.shields.io/badge/ANDROID-8.0%2B-blue?style=flat-square" alt="Android 8.0+">
<img src="https://img.shields.io/badge/ROOT-NOT%20REQUIRED-success?style=flat-square" alt="No Root">
<img src="https://img.shields.io/badge/VERSION-0.5.0%20PREVIEW-purple?style=flat-square" alt="Version">

</div>

---

## ◈ Introduction

**EdUo** is an intelligent AI-powered mobile agent designed to transform your Android device into an interactive digital environment.

Unlike traditional AI assistants that only respond to questions, EdUo is designed to interact with your device and perform supported actions on your behalf.

Imagine having an AI assistant that can understand your instructions, navigate available device capabilities, access authorized files, manage documents, launch applications, and help complete everyday tasks.

Simply tell EdUo what you need. Your assistant understands the request, determines the available actions, and works toward completing the task.

> **AI that doesn't just talk. AI that helps you get things done.**

---

## ✦ Key Features

### ◈ Workspace & Local Profile

- Black and baby-blue native Android interface with an open chat layout and spacious typography
- Short message, page, and menu transitions that respect the system animation setting
- Side menu for Chat, Permissions, and Account
- Settings beside your profile photo at the bottom of the menu
- Persistent chat and draft when moving between workspace pages
- Optional device-local display name and profile photo
- Guest access with no EdUo sign-in required

Profile photos are imported through Android's picker, reduced to a private thumbnail, and stored on the device without retaining the original picker URI. Your local name and photo are excluded from provider messages and settings exports. Google sign-in is not included in this preview.

### ◈ Intelligent AI Agent

- Natural language interaction
- Context-aware conversations
- Multi-step task execution
- Intelligent tool selection
- Custom assistant instructions
- Task cancellation and execution controls

### ◈ Device Interaction

- Access authorized folders and files
- Read and manage supported documents
- Create and edit text files
- Organize directories
- Discover installed applications
- Launch supported applications
- Open websites through your browser
- Retrieve basic device information

### ◈ Multiple AI Providers

Connect your preferred AI service and choose the model that fits your needs.

| Provider | Availability |
| :--- | :---: |
| OpenAI | ✅ Supported |
| Anthropic Claude | ✅ Supported |
| Google Gemini | ✅ Supported |
| OpenRouter | ✅ Supported |
| Groq | ✅ Supported |
| DeepSeek | ✅ Supported |
| Mistral | ✅ Supported |
| xAI | ✅ Supported |
| Together AI | ✅ Supported |
| Fireworks AI | ✅ Supported |
| Cerebras | ✅ Supported |
| Perplexity | ✅ Supported |
| NVIDIA | ✅ Supported |
| Custom Providers | ✅ Supported |

### ◈ API Format & Responses Endpoints

Open **Settings → Providers → API format** for any OpenAI-compatible profile. Choose **Responses** if your endpoint requires `/v1/responses`, or **Chat Completions** to retain that format explicitly. Both an API base URL such as `https://example.com/v1` and a full compatible endpoint URL are accepted. Model discovery continues to use the base URL.

**Auto** preserves existing profiles. It retries once using Responses only when an HTTP 400 error explicitly retires Chat Completions in favor of Responses, on the same configured endpoint origin. Authentication failures, quota errors, redirects, and network failures are not retried with another format. A successful upgrade is remembered for that endpoint during the current app session.

Responses requests use stateless local history with `store: false`, including function calls, matching tool results, and encrypted reasoning replay items. Unfinished or malformed responses are rejected before device tools execute. The local profile photo and display name are excluded from requests. External providers still process your messages and tool results under their own policies.

### ◈ Advanced AI Configuration

- Independent provider profiles
- Custom API endpoints
- API credential management
- Model discovery where available
- Model search and selection
- Generation parameter customization
- Configurable response limits
- Network timeout settings

### ◈ Personalized Agent Settings

Configure how your assistant operates:

- Individual tool permissions
- File access controls
- Application access controls
- Browser access controls
- Execution limits
- Confirmation requirements
- Custom agent instructions

---

## ◈ How EdUo Works

EdUo is built around a simple interaction model:

| Step | Stage | Description |
| :---: | :--- | :--- |
| 1 | **You give an instruction** | Describe what you want in natural language. |
| 2 | **The AI understands** | Your selected model interprets the request. |
| 3 | **The agent plans** | Available capabilities are considered. |
| 4 | **Actions are requested** | The agent uses permitted device tools. |
| 5 | **You stay in control** | Required confirmations are presented before protected operations. |
| 6 | **The result is returned** | The assistant reports the outcome. |

The goal is to make interacting with your smartphone feel more natural, direct, and intelligent.

---

## ◈ Privacy & Security

Your device belongs to you. Your permissions should remain under your control.

EdUo includes a permission-based approach to device interaction:

-  No root access required
-  Restricted folder access
-  Android-managed storage permissions
-  Encrypted API credential storage
-  Protected operations require confirmation
-  Individual API key removal
-  Configurable execution limits
-  Ability to revoke folder access
-  Stop controls for active tasks

> [!IMPORTANT]
> When using an external AI provider, conversation content and information accessed by the agent may be sent to that provider. Only grant permissions and share information you trust.

---

## ◈ Getting Started

1. Download the [latest release](https://github.com/MITTO-m4x/EdUo/releases).
2. Install and open EdUo.
3. Open the side menu and tap **Settings** beside your profile photo at the bottom.
4. Configure your preferred AI provider.
5. Enter your API key.
6. Select an available model.
7. Open **Permissions** from the side menu.
8. Grant access to your chosen folder.
9. Enable the device tools you want to use.
10. Start chatting with your AI agent.

**You're ready to go.**

You can also try the **Offline demo** without an API key. EdUo account sign-in is optional; external-provider credentials are separate. **Stop** remains available in the workspace and inside the open side menu while a task runs.

---

## ◈ Help & Support

Need assistance? Encountered an issue? Have an idea for improving EdUo?

| Category | Description |
| :--- | :--- |
|  Bug Reports | Report crashes, unexpected behavior, and errors. |
|  Configuration Help | Get assistance with providers, models, and permissions. |
|  Feature Requests | Suggest new capabilities and improvements. |
|  General Support | Ask questions about using EdUo. |
|  Compatibility | Report device-specific or Android compatibility issues. |

### Reporting an Issue

To help us understand and resolve your problem faster, please include:

- Application version
- Android version
- Description of the issue
- Steps to reproduce the problem
- Screenshots or error messages when available

> [!CAUTION]
> Please never include API keys, passwords, or private credentials in your reports.

<div align="center">

<a href="https://github.com/MITTO-m4x/EdUo/issues">
  <img src="https://img.shields.io/badge/OPEN%20A%20SUPPORT%20REQUEST-8A2BE2?style=for-the-badge&logo=github&logoColor=white" alt="Open Support Request">
</a>

</div>

---

## ◈ Important Notes

> [!NOTE]
> EdUo is currently in **Preview**.

- Some capabilities depend on the selected AI provider, model, Android version, account availability, and granted permissions.
- External AI services may require separate accounts and API usage credits.
- Application launching does not automatically provide control over the internal interfaces of third-party applications.

---

## ◈ Project Information

| Information | Details |
| :--- | :--- |
| **Project** | EdUo |
| **Version** | 0.5.0 Preview |
| **Platform** | Android |
| **Minimum Android** | 8.0 |
| **Root Access** | Not Required |
| **Interface** | English |
| **Project Status** | Preview |
| **Owner** | [MITTO-m4x](https://github.com/MITTO-m4x) |

<div align="center">

[Official Repository](https://github.com/MITTO-m4x/EdUo) &nbsp;•&nbsp; [Releases](https://github.com/MITTO-m4x/EdUo/releases) &nbsp;•&nbsp; [Support](https://github.com/MITTO-m4x/EdUo/issues)

---

**EdUo**
<br>
<sub>Intelligence Beyond Conversation.</sub>

<br>

**MITTO,Neo Studio**
<br>
<sub>Designed with Vision. Built for Innovation.</sub>

</div>
