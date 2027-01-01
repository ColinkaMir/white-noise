<p align="center">
  <img src="docs/icon.svg" width="112" alt="White Noise icon">
</p>

<h1 align="center">White Noise</h1>

<p align="center">
  A one-button white noise app for Android, made for a baby's sleep.<br>
  Endless, seamless, gentle on start and stop. No ads, no account, no internet.
</p>

<p align="center">
  <a href="../../releases/latest"><img src="https://img.shields.io/github/v/release/ColinkaMir/white-noise?label=download&color=D97757" alt="Download"></a>
  <img src="https://img.shields.io/badge/Android-10%2B-5A9BEA" alt="Android 10+">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-73726C" alt="MIT"></a>
</p>

<p align="center">
  <img src="docs/screenshots.png" width="560" alt="Light theme playing, dark theme stopped">
</p>

<p align="center"><b><a href="https://colinkamir.github.io/white-noise/">▶ Try it in the browser</a></b>, no install, or get the Android app below.</p>

## Why

Many babies fall asleep to white noise videos. Playing one means keeping a video app open,
and the video ends after a few hours, although it is the same sound on a loop.
This app does one thing: you tap the big button and the noise plays, as long as you need.

## Features

- **One big button.** Tap to start, tap again to stop.
- **Smooth fade.** The volume rises slowly on start and falls slowly on stop. No click, no jolt.
  Fade in: 3–60 s, fade out: 1–30 s.
- **Truly endless.** The noise is generated live, so there is no loop and no audible seam.
- **Screen off.** Keeps playing in the background with the screen off.
- **Lock screen controls.** A media player on the lock screen, and a Quick Settings tile you can tap
  without unlocking the phone.
- **Keep noise out of headphones.** Keep the noise on the phone speaker while your headphones stay free: watch
  videos or listen to music next to a sleeping baby. The noise gets its own volume slider, since the
  volume keys then control the headphones; its right half goes past the system speaker volume. Works best with Bluetooth and USB-C headphones; whether the
  speaker and headphones can play at the same time depends on the phone.
- **Seven sounds**, from bright to dark: White, Soft, Pink, Warm, Brown, Deep, Rumble.
  Switching crossfades while it plays.
- **Dark theme by default**, with a toggle for the light one in the corner.
- **15 languages.** The app follows the system language: English, Русский, Українська, Беларуская,
  Қазақ, Polski, Deutsch, Français, Español, Português, Italiano, Türkçe, 简体中文, 日本語, 한국어.
  On Android 13+ you can also pick a language for this app alone in system settings.
- **Polite with other audio.** It quiets down during a call and resumes after; it stops when
  another player takes over.
- **Light on data and battery.** The noise is computed on the phone, so it uses no data at all, and the
  generator takes a fraction of a percent of one CPU core (about 0.1% on a server core per stereo stream).
- **Private.** No internet permission, no analytics, nothing leaves the phone.
- **Web version** at https://colinkamir.github.io/white-noise/: the same button and sounds in any browser,
  iPhone included, and it works offline once opened. The Android app is still the one to use at night:
  browsers may pause a page when the screen is off.

## Safe use

Keep the phone as far from the crib as you can, 2 metres or more, and never inside it. Keep the volume
low: quieter than normal conversation. A study in *Pediatrics* found that even at 30 cm most infant
sleep sound machines were louder than the 50 dB limit for hospital nurseries
([Hugh et al., 2014](https://doi.org/10.1542/peds.2013-3617)). The app shows this advice behind the ⓘ button.

## Install

Pick one; all three give the same developer-signed APK, so you can switch later without reinstalling.

<p>
  <a href="../../releases/latest"><img src="https://img.shields.io/badge/GitHub-Releases-141413?logo=github" alt="GitHub Releases" height="28"></a>
  <a href="https://colinkamir.github.io/fdroid/"><img src="https://img.shields.io/badge/F--Droid-our_repo-1976D2?logo=f-droid&logoColor=white" alt="F-Droid repo" height="28"></a>
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/ColinkaMir/white-noise"><img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="28"></a>
</p>

- **GitHub:** download `WhiteNoise-<version>.apk` from the [latest release](../../releases/latest), open it on the phone
  and allow installing from that source when asked.
- **F-Droid repo** (auto-updates in F-Droid, Droid-ify, Neo Store): open https://colinkamir.github.io/fdroid/ on the
  phone and tap *Add to F-Droid*, or add this address in your client:
  `https://colinkamir.github.io/fdroid/repo?fingerprint=6906ACD99F37AECAD3112E5000C12FB38071FCCBD12836D49FF9EB7C7056304A`
- **Obtainium** (auto-updates from GitHub releases): tap the badge above, or add `https://github.com/ColinkaMir/white-noise`.

On first launch, allow notifications: the stop button lives there.

On phones with aggressive battery savers (OnePlus, Xiaomi, Huawei…), if the sound stops with the
screen off: Settings → Apps → White Noise → Battery → Unrestricted.

To add the tile: pull down Quick Settings → edit (pencil) → drag **White Noise** into place.

## How the sound is made

Every sample is computed on the fly at 48 kHz stereo, with independent left and right channels.

| Sound | Recipe |
|---|---|
| White | Uniform random samples (xorshift) |
| Soft | White through a 2 kHz low-pass |
| Pink | White through Paul Kellet's pink filter, −3 dB/octave |
| Warm | Pink and brown mixed |
| Brown | Leaky integrator over white, −6 dB/octave |
| Deep | Brown through a 400 Hz low-pass |
| Rumble | Brown through two 200 Hz low-pass stages |

All sounds are matched by RMS level, so switching does not jump in loudness. The fade follows a
squared curve, which the ear hears as an even rise. Deep and Rumble are mostly low frequencies:
a phone speaker plays them quietly, a Bluetooth speaker plays them in full.

Playback runs in a `mediaPlayback` foreground service with a partial wake lock and audio focus,
and a `MediaSession` drives the lock screen controls. In this mode the track is pinned to the
built-in speaker with `AudioTrack.setPreferredDevice`, tagged as accessibility audio (Android honours a
forced route only when every active player of the same kind asks for one, and other apps play "media"),
and the app takes no audio focus, so other apps playing in headphones do not silence it.

## Build

Requires JDK 17 and the Android SDK (platform 35, build-tools 35.0.0).

```sh
./gradlew assembleDebug
# app/build/outputs/apk/debug/app-debug.apk
```

Release builds are signed when `SIGNING_PROPERTIES` points to a properties file with
`storeFile`, `storePassword`, `keyAlias` and `keyPassword`; otherwise the release APK is unsigned.

The code is plain Kotlin on the Android framework, with no AndroidX or other dependencies.

The web version lives in `docs/` (served by GitHub Pages): an AudioWorklet with the same recipes as the
app, and texts generated from the app's `strings.xml` by `tools/gen_i18n.py`.

## Privacy

See [PRIVACY.md](PRIVACY.md): no data is collected.

## License

[MIT](LICENSE)
