# VisionMate ♿

Voice-first Android assistant and navigation aid prototype for people with visual impairments.

## Current prototype features
- Spoken commands using Android SpeechRecognizer.
- Spoken responses using Android TextToSpeech.
- Camera preview and on-device ML Kit object detection.
- Current-location lookup using Android location services (runtime permission required).
- Pedestrian navigation hand-off to Google Maps using a destination query.
- Safe communication hand-off: opens the SMS composer with a prefilled recipient/message; the user reviews and sends it. Calls open the dialer for confirmation.

## Important limitations
This is an early prototype, **not a certified mobility aid**. It does not guarantee obstacle detection, distance measurement, safe road-crossing decisions, continuous turn-by-turn guidance, or reliable indoor navigation. Do not use it as a replacement for a white cane, guide dog, or established mobility aid. Test only in safe, supervised environments.

The current Google Maps integration launches Google Maps navigation; it does not read live turn-by-turn instructions back into VisionMate. Camera detections are labels only and do not establish obstacle distance or whether a route is safe. The app does not silently send messages or place calls.

## OpenAI-powered scene descriptions

VisionMate 0.4.0 can capture a still image only when the user taps **Describe what is ahead with AI** (or says **describe**). The image is sent to the Python backend in `backend/`, which calls the OpenAI Responses API and returns a short spoken description. The camera stays quiet between explicit requests.

**The OpenAI API key must never be placed in the Android app, Gradle files, GitHub source, or APK.** Deploy the backend using the root `render.yaml`, then add a newly created `OPENAI_API_KEY` in the Render service's environment settings. See [backend/README.md](backend/README.md).

Configure the Android build with the public backend URL (not the OpenAI key):

```bash
gradle assembleDebug -PVISIONMATE_API_BASE_URL=https://YOUR-SERVICE.onrender.com/
```

For GitHub Actions builds, add the non-secret repository variable `VISIONMATE_API_BASE_URL` under Settings → Secrets and variables → Actions → Variables. The workflow passes it to Gradle. If it is not configured, the app displays a setup message and the AI description feature remains unavailable.

Camera images are transmitted to your backend and OpenAI only after the user explicitly requests a description. AI descriptions can be incorrect and are not a substitute for a cane, guide dog, or independent safety checks.

## Build with GitHub Actions
1. Open the **Actions** tab.
2. Enable workflows if GitHub prompts you.
3. Run **Build VisionMate APK** (or push a commit to `main`).
4. Download the `VisionMate-debug-apk` artifact from a successful run.
5. Extract the ZIP and install `app-debug.apk` on an Android device (Android 7.0/API 24 or later).

## Build locally
Requirements: Android SDK, JDK 17, and Gradle 8.9.

```bash
gradle assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`.

## Configure and use
- Install and grant Camera, Microphone, and Location permissions when prompted.
- Tap **Start camera** to view the camera and receive object-label announcements.
- Tap **Speak** and say a supported command:
  - "Navigate to Bangalore"
  - "Where am I?"
  - "Send message to Rahul saying I will be late"
  - "Call 9876543210"
  - "Stop camera"
- For SMS, VisionMate opens the messaging composer; review and send manually.
- For navigation, VisionMate opens Google Maps with a walking route request. Verify the route and surroundings independently.

## Privacy
Camera frames are processed on-device by ML Kit in this prototype. Speech recognition may use the Android device's configured speech service and network. Location is accessed only after permission and when the location command is used. Do not commit API keys, personal data, contact exports, or signing credentials.

## Roadmap
- Robust conversational intent handling and multilingual voice support.
- Live route-step integration using supported Google Maps Platform APIs.
- Better obstacle awareness with depth estimation and calibrated uncertainty.
- Offline speech and vision options.
- Accessibility testing with blind and low-vision participants, under appropriate supervision.

## License
MIT — see [LICENSE](LICENSE).
