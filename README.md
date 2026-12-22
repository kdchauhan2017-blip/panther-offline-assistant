# Panther — offline voice assistant for Android

A voice assistant that runs the phone with your voice, mostly without the internet.

Say **"ok panther"** or **"ok mate"**, or long-press the power button, and Panther opens a floating panel, listens, and does the thing: opens apps, sets alarms, calls contacts, sends WhatsApp messages, plays music, controls the torch and volume, reads the time and battery, does arithmetic.

Commands are handled **on the device** by a fast rule engine with an embedding-based fallback, so the common ones work in airplane mode with no account, no sign-in and no server.

It also understands **English, Hindi and Gujarati** — spoken in the native script or romanised ("mujhe ek message karna hai", "avaj ochho karo").

---

## What it does

| Area | Examples |
| --- | --- |
| Apps | "open WhatsApp", "play store kholo", "pull up Instagram" |
| Torch | "torch on", "andhera hai", "ટોર્ચ બંધ કરો" |
| Volume | "volume 50 percent", "awaaz kam karo", "avaj vadharo" |
| Music | "play Kesariya", "next song", "play my bhajan playlist from Melody Player" |
| Alarms | "alarm at 6:30 am", "alarm after 5 minutes", "cancel the alarm" |
| Calls | "call amma", "panchul ne call karo", "call 9876543210" |
| Messages | "message tanish saying hi", "amma ko bol do I'm late", "… on Telegram" |
| Info | "battery", "what's the time", "12 times 8" |

Two commands in one breath work too: *"turn on mobile data and turn off the torch"*.

## Optional: real answers

Add an API key in Settings and anything that isn't a command goes to a cloud model — questions like *"why is the sky blue"*. The model can also name a command (`CMD:open Play Store`) which Panther then runs locally, so actions stay on the device.

Supported services, detected from the key itself: **Google Gemini, Sarvam, OpenAI, Groq, OpenRouter, xAI**. Leave the model field blank and it uses each provider's current default, with automatic fallback if a model is retired or overloaded.

Without a key, Panther stays a pure offline command assistant.

## Privacy

- No account, no telemetry, no analytics.
- Commands never leave the phone.
- Only questions you ask **and only when a key is saved** are sent to the provider you chose.
- Speech recognition uses Google's on-device model when offline, the network model when online.

## Install

Download the APK from [Releases](../../releases) and sideload it. Android 8.0 (API 26) or newer.

On first run, grant microphone, overlay and notification access. Contacts, phone and SMS permissions are only needed for calls and messages.

## Build

Panther is built without Gradle, using the Android SDK build tools directly:

```bash
# requires: JDK 17, Android SDK platform 34, build-tools 34.0.0
bash build.sh
```

Not committed to this repo (downloaded by the build):
- Vosk Indian-English wake-word model
- Vosk speaker model (voice ID)
- ONNX Runtime + MiniLM embedding model
- native Vosk/JNA libraries

## Limits, honestly

- **Groups can't be messaged** — WhatsApp exposes no way to open a group chat from another app.
- **Telegram and Instagram** accept a share, not a contact name, so Panther opens the share sheet with your text ready.
- **Mobile data, Bluetooth and airplane mode** are restricted by Android for third-party apps; Panther opens the right settings panel instead.
- **Calls and messages from the lock screen** need an unlock.
- Wake-word matching is a small local model, not a cloud hotword — it occasionally misses in noise.

## Licence

MIT — see [LICENSE](LICENSE).

Not affiliated with Google, Apple, WhatsApp or Telegram.
