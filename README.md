# Focus2Unlock

<p align="center">
  <img src="public/assets/aistudio/screenshot_1_c0cba4a1.png" alt="Focus2Unlock app preview" width="280">
</p>

<p align="center">
  <strong>Put the phone down. Unlock your time.</strong>
</p>

<p align="center">
  A tactile Android focus app that turns real-world self-control into earned screen time.
</p>

---

## What is Focus2Unlock?

**Focus2Unlock** is an Android focus timer built around a simple physical ritual: place your phone face down to begin a session. While the phone stays down, the app tracks focused time and, when your session ends, converts that effort into a limited window of social app access.

The goal is not another distracting counter. It is a fair exchange:

> **Focus first. Earn reward time. Stay in control.**

## How it works

1. Choose a focus duration and set your ratio.
2. Place the phone face down for a 5-second confirmation.
3. Keep the phone down while the active session runs.
4. Complete the session to unlock a capped reward window.
5. Reward time counts down only when you use the restricted apps.

If the phone is lifted during a session, Focus2Unlock pauses and asks for confirmation before the cycle can continue.

### The focus loop

- **Focus session** - Selected apps and websites stay blocked.
- **Completion** - Focused minutes become a balance of reward time.
- **Reward window** - Restricted apps unlock for a limited, daily-capped period.
- **Daily reset** - Reward usage resets at midnight.

## Features

### Tactile focus sessions

- Start sessions with an accelerometer and proximity-based face-down gesture
- 5-second face-down confirmation before starting
- Lift detection with pause and resume confirmation
- Overtime timer mode
- Persistent session state across app restarts

### Earned app access

- Configurable focus-to-reward ratios
- Daily reward-time caps
- Usage-based monitoring of selected social apps
- Lock shield shown instead of blocked content
- Automatic transitions from reward mode back to focus protection

### Web and content blocking

- Accessibility-based adult-content filtering
- Custom blocked websites and domain batches
- Custom blocked keyword batches
- Safety controls for the blocking service

### Progress and motivation

- Focus journal with session history
- Focus streak tracking
- Daily focused-time statistics
- Streak and focused-today home screen widgets
- Boot and alarm receivers that restore active cycles

### Privacy-minded architecture

- Local Room database for focus history
- DataStore preferences for settings and active state
- No VPN service or remote account dependency required
- Permissions are requested only for the device features that power blocking and monitoring

## Built with

- Kotlin
- Jetpack Compose + Material 3
- Android Sensor APIs
- Room persistence
- DataStore Preferences
- WorkManager
- Glance App Widgets
- Android Accessibility Service
- Device Admin APIs
- Gradle Kotlin DSL

## Requirements

- Android 7.0 or newer (`minSdk 24`)
- Android Studio with JDK 17 or compatible Gradle toolchain support
- Android SDK 37
- A physical device is recommended for sensor and accessibility testing

## Build from source

```bash
git clone https://github.com/CODERAKS11/Focus2Unlock.git
cd Focus2Unlock
./gradlew assembleDebug
```

The debug APK will be created at:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Open the project in Android Studio, select an emulator or device, and run the `app` configuration.

## Required permissions and setup

On first use, Focus2Unlock guides you through the Android permissions needed for its features.

| Permission or service | Purpose |
|---|---|
| Usage Access | Detect when selected social apps are opened |
| Accessibility Service | Inspect web content and filter blocked sites or keywords |
| Device Admin | Add a stronger lock policy to focus sessions |
| Notifications | Show focus, warning, and monitoring states |
| Overlay permission | Display lock shields over blocked apps |
| Sensor access | Detect face-down placement and phone lift events |
| Alarm / boot access | Preserve sessions and restore monitoring after reboot |

> **Note:** Focus2Unlock is a personal focus tool, not a complete anti-tampering or parental-control system. Device features vary by Android version and manufacturer, and accessibility or usage data availability depends on system settings.

## Configuration

The project includes a `.env.example` file for optional secret configuration through the Gradle Secrets plugin.

```properties
GEMINI_API_KEY=MY_GEMINI_API_KEY
```

Only add real secrets locally. Never commit a populated `.env` or production key to the repository.

## Project structure

```text
app/src/main/java/com/example/
├── blocker/       App locking, accessibility filtering, and permissions
├── data/          Room entities, repository, preferences, and cycle engine
├── sensor/        Face-down and lift detection
├── ui/            Jetpack Compose screens and ViewModels
├── widget/        Glance home screen widgets
├── FaceDownApp.kt Application initialization
└── MainActivity.kt App entry point
```

## Testing

Run the JVM test suite:

```bash
./gradlew test
```

Run Android instrumentation tests where available:

```bash
./gradlew connectedAndroidTest
```

## Contributing

Contributions are welcome. Good areas to help include:

- Multi-device and Android OEM compatibility
- Blocker reliability and accessibility edge cases
- Focus session and reward-engine tests
- Compose UI improvements and accessibility
- Documentation and localization

Before submitting a change:

1. Create a focused branch.
2. Keep changes isolated and documented.
3. Run the relevant Gradle tests.
4. Open a pull request with screenshots or behavior notes for UI changes.

## License

No license has been added to this repository yet. All rights are therefore not explicitly granted for reuse or redistribution.

---

<p align="center">
  <em>Small interruptions become lost hours. Focus2Unlock is built to put the choice back in your hands.</em>
</p>
