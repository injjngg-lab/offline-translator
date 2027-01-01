# Privacy Policy

> Version 1.0 (draft) · Effective date: [TBD] · Last updated: 2026-12-12
>
> Items in [brackets] must be completed before publication. This policy describes the app's actual behavior and must be updated whenever that behavior changes. The Chinese version prevails for users in mainland China.

## Summary

"[App Name]" (the "App") is an **offline** speech translation app provided by [Developer / Company legal name] ("we").

**In short: by default, speech recognition, translation and text-to-speech all run on your phone. We operate no server that receives your audio or conversations, and the App contains no analytics or advertising SDKs.**

Only if you turn on **Online Enhancement** will the text to be translated be sent to a third-party AI provider **that you choose, using an API key that you supply**.

---

## 1. What we process and why

### 1.1 Microphone audio

- **Purpose**: real-time recognition of what you and the other person say, so it can be translated.
- **How**: audio is processed in **memory**, segment by segment, by the on-device speech recognition model and discarded right after recognition. **Audio is never written to storage, never saved as a file and never uploaded.** We have no access to it.
- **Permission**: `RECORD_AUDIO`. Recording happens only after you tap to start listening and stops automatically when the App goes to the background. You can revoke the permission at any time in system settings; voice translation will then be unavailable.

### 1.2 Conversation history (recognized text and translations)

- **Purpose**: to show the conversation on screen, replay speech, and—only when Online Enhancement is on—provide context for better translations (see 1.4).
- **Storage**: **on your phone only** (App-private storage or memory). It is never sent to us. System cloud backup is disabled for the App (`allowBackup=false`).
- **Deletion**: **clear all history with one tap** on the conversation screen. Uninstalling the App deletes all local data.

### 1.3 Text-to-speech

- English, Japanese and Vietnamese use a built-in on-device voice model.
- Chinese, Thai and some other languages use **your phone's system text-to-speech engine**. The translated text is handed to that engine and handled by its provider under its own privacy policy. Most system engines synthesize on the device; some "network voices" may go online. You can choose the engine and download offline voices in your phone's text-to-speech settings.

### 1.4 Online Enhancement (off by default, optional)

- **Off by default.** It works only after you switch it on, pick a provider and enter your own API key. You can switch it off at any time.
- **What is sent**: after each utterance, the App sends **the recognized text of that utterance**, the source and target languages, **the original text and translation of up to 6 recent turns (as context)**, plus the model name and your API key, over HTTPS **directly to the provider you selected**. **No audio and no device identifiers are sent.**
- **Recipient**: the provider you choose from the list (e.g., DeepSeek, Qwen, Doubao, Kimi, Zhipu GLM, OpenAI, Google Gemini, Anthropic Claude) or a custom compatible endpoint you enter. This data **does not pass through our servers** and we cannot see it. The provider's privacy policy and terms govern its handling; please review them before enabling. Some providers are located outside your country; choosing one means you are sending the text abroad.
- **API key**: obtained and entered by you, stored locally and encrypted with the system keystore (falling back to App-private storage on the rare devices that do not support it). It is used only to call your chosen provider.
- If the request times out or fails, the App falls back to on-device translation.

### 1.5 Model downloads

- On first use the App downloads speech recognition, translation and voice models directly from their hosting sites (GitHub, Hugging Face, or a mirror / custom URL you set). Those sites receive your IP address and similar connection data under their own policies. We do not collect it.
- You may instead download the translation model on a computer and import it; the App only reads and copies the selected file into its private storage.

### 1.6 Crash reports

- If the App terminates abnormally, it creates a local crash report (error details, device model, Android version, CPU architecture, memory size, App version) and shows it to you on the next launch. **We receive it only if you tap "Copy" and send it to us yourself.** Nothing is uploaded automatically.

### 1.7 What we do not do

- We do not collect your name, phone number, contacts, location or device identifiers (IMEI, Android ID, advertising ID, etc.).
- No third-party analytics, advertising, push or crash-reporting SDKs.
- No account or sign-up.
- No profiling, personalized recommendations or automated decision-making.
- We do not sell, share or provide your personal information to third parties (except the Online Enhancement you enable, see 1.4).

---

## 2. Permissions

| Permission | Purpose | If not granted |
|------------|---------|----------------|
| Microphone `RECORD_AUDIO` | Real-time speech recognition | Voice translation unavailable |
| Internet `INTERNET` | Download models; reach your chosen provider when Online Enhancement is on | No downloads / no Online Enhancement; offline features keep working once models are installed |
| Network state `ACCESS_NETWORK_STATE` | Check connectivity | Normal permission, granted automatically |

The App does not request storage, location, contacts, camera or phone permissions. Model import uses the system file picker and can access only the single file you select.

---

## 3. Your rights

You have the right to know, decide, access, copy, correct and delete your personal information, and to withdraw consent. Because all data stays on your phone, you can exercise these rights directly: view and copy history on screen; clear history with one tap; clear your API key in settings; clear App data or uninstall to remove everything; revoke the microphone permission or switch off Online Enhancement to withdraw consent. For help, contact us (see below); we will respond within 15 business days.

---

## 4. Children

The App is not directed to children under 14 (or the minimum age required in your jurisdiction, e.g., 13 under COPPA) and we do not knowingly collect children's personal information. Children should use the App only with a parent's or guardian's consent and supervision, and **should not enable Online Enhancement without that consent**. Parents who believe a child sent information to a third-party provider may contact us for assistance or contact the provider directly.

---

## 5. Security

Audio never touches storage; history and settings live in App-private storage inaccessible to other apps; API keys are encrypted; network requests use HTTPS. A lost, rooted or malware-infected phone may still expose local data, so please keep your device secure.

---

## 6. Changes

We will notify you in the App of any update to this policy and will ask for your consent again if the purpose, method or scope of processing changes materially.

---

## 7. Contact

- Developer / Operator: [Legal name]
- Address: [Address]
- Privacy contact email: [privacy@example.com]
- Other: [Phone / Website]

---

## Appendix A: Personal information inventory

| Data | When | Purpose | Stored | Leaves the phone? |
|------|------|---------|--------|-------------------|
| Microphone audio | After you start listening | Speech recognition | Memory only, discarded after recognition | No |
| Recognized text & translations | Every conversation | Display, replay, translation context | On device until you clear it or uninstall | Only with Online Enhancement on: current utterance + up to 6 recent turns, to your chosen provider |
| Text to be spoken | During playback | Speech synthesis | Not stored | Only if your system TTS engine uses network voices |
| Provider, endpoint, model name, API key | When you configure Online Enhancement | Call your chosen service | On device, encrypted | Sent to that provider for authentication |
| App settings | When you change settings | Remember preferences | On device | No |
| Crash report (error, device model, OS version, CPU architecture, memory, App version) | Abnormal exit | Troubleshooting | On device, shown once | Only if you copy and send it to us |
| IP address / connection data | Model download, Online Enhancement | Network connection | Not stored by us | Received by hosting sites / providers under their policies |

## Appendix B: Google Play Data safety (suggested answers)

- Collects or shares required user data types: **Yes** (only because Online Enhancement can send text to a user-chosen provider; answer "No" if that feature is removed).
- Data encrypted in transit: **Yes** (HTTPS).
- Users can request deletion: **Yes** (in-app clear; nothing is stored on our servers).
- Audio → Voice or sound recordings: **Not collected** (processed on device only).
- Messages / Other user-generated content: **Collected and shared, optional**, purpose "App functionality", processed ephemerally; shared only with the AI provider the user selects.
- Crash logs, device IDs, location, personal info, financial, health, contacts, photos, files, calendar, web browsing: **Not collected**.
- Contains ads: **No**. Target audience: 13+ (or 18+) to stay outside the Families policy.
