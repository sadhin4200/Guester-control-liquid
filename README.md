# Gesture Control — Liquid

A professional Android application for hands-free phone control using hand
gestures. The front camera detects hand movements with MediaPipe Hand
Landmarker — processed entirely on-device — and an Accessibility service
performs the corresponding scroll, tap and like actions. No need to touch
the screen.

## Dashboard
- iOS-style **Liquid Glass** theme: frosted-glass cards and capsule buttons
  over an aurora gradient
- Live status, total gesture count, session time and a setup checklist

## Gestures
| Gesture | Action |
|---|---|
| ☝️ One finger | Scroll up |
| ✌️ Two fingers | Scroll down |
| 👍 Thumbs up | Like (double tap) |
| ✊ Fist | Pause / play |
| ✋ Open palm hold | Volume up (gradual, while held) |
| 🤟 Three fingers hold | Volume down (gradual, while held) |

A floating glass button is available while the service runs: tap to pause,
drag to move, long-press to stop.

## Control Modes
- **Gesture Mode** — hand gestures perform scroll, like, pause and volume actions.
- **Cursor Mode** — make a fist and move your hand to move the on-screen
  cursor; show one finger to click, two fingers to go back. Hold a still fist for 5 seconds to activate or deactivate the cursor.
  Switch modes from the dashboard; the floating-button permission is required
  to display the cursor.

## Customization
- Tap any gesture in the **Gesture Customization** section to change its
  action (scroll up/down, like, pause/play, volume up, or disabled).
- **Sensitivity**: Fast / Normal / Relaxed — applied instantly, even while
  the service is running.
- Settings are saved on the device; reset to defaults at any time.

## Performance
- GPU delegate first, CPU fallback
- 480×360 analysis frames, ~25 fps cap, single inference at a time with
  stale frames dropped
- Short hold times and cooldown for immediate, accurate response

## Build the APK (GitHub Actions)
1. Open the **Actions** tab → **Build APK** → **Run workflow**
   (it also runs automatically on every push).
2. When the run finishes, download **Artifacts →
   GestureControl-debug-apk** and extract `app-debug.apk`.
3. Install the APK, grant the camera permission, enable **Gesture Control**
   in Accessibility settings, optionally allow the floating button, then
   tap **START**.

> The hand model (`hand_landmarker.task`) is downloaded automatically during
> the GitHub Actions build. For a local Android Studio build, place the model
> in `app/src/main/assets/` (JDK 17, Gradle 8.7).

## About the Developer

**MD SADIQUL ISLAM** — App Developer & Builder

Degree student (2nd year) at Gaibandha Govt. College. I build practical
Android applications that solve everyday problems with clean design, fast
performance and a polished user experience. Gesture Control reflects my focus
on accessible, hands-free interaction powered by on-device machine learning.

- Email: mdsadikul0islam@gmail.com
- GitHub: [@sadhin4200](https://github.com/sadhin4200)
