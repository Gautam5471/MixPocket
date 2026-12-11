# MixPocket

MixPocket (`com.loopharbor.music`) is a native Android music and video player built with Kotlin, Jetpack Compose, Material 3, Room, AndroidX Media3, Firebase Authentication, Cloud Firestore, Jamendo API v3.0, and YouTube Data API v3 / IFrame Player API.

## Implemented Features

- **Built-in Demo Catalog**: 10 openly licensed tracks across Acoustic, Jazz, Ambient, and Electronic with bundled vector cover art and an in-app Credits & Licenses screen.
- **Jamendo Online Search & Offline Downloads**: Search Jamendo by song or artist with debounced typing and pagination. Tracks with `audiodownload_allowed = true` can be downloaded in app-private storage via Media3 `DownloadManager` + `SimpleCache` (queued, progress, completed, failed/retry, cancel, remove). Stream-only tracks display **Streaming only**.
- **Local Audio Import**: Import personal **MP3** and **M4A** files from the Library using Android's system file picker (`OpenDocument`). Files are copied into app-private storage and persisted in Room so they remain playable offline after app restarts.
- **Playlists & Explainable Recommendations**: Create, rename, and delete playlists; add, remove, and reorder tracks; play playlists in order. On-device `RecommendationEngine` provides a multi-genre cold-start mix and updates recommendations using recency-weighted listening history (counting qualifying continuous listens of 15s or half-track duration without counting seeks).
- **Firebase Accounts & Per-User Sync**: Email/Password sign-up, log-in, password reset, and sign-out via Firebase Authentication, with profiles, playlists, ordered tracks, listening history, and preferences synced under `users/{uid}` in Cloud Firestore. Guest mode works without an account, and first sign-in offers idempotent guest-data import.
- **YouTube Music Search & In-App Player**:
  - Live search in YouTube's Music category (`videoCategoryId=10`) after 3+ characters and a 600 ms pause, with request cancellation, query deduplication, and in-memory caching.
  - Visible in-app playback via the official YouTube IFrame Player API inside an Android `WebView`, with **Previous**, **Next**, Android Sharesheet **Share** (`https://www.youtube.com/watch?v=<videoId>`), **Autoplay similar songs** toggle, **Up next** list, and full-screen support (`WebChromeClient.onShowCustomView` / `onHideCustomView` + `BackHandler`).

---

## Playback & Offline Support by Content Type

| Content Source | Background Playback & Media Notification | Offline Playback | Notes |
| --- | --- | --- | --- |
| Built-in Demo Catalog | Yes (Media3 `MediaSessionService`) | Yes (when downloaded) | Streams over HTTPS; prefers local `SimpleCache` copy when downloaded |
| Jamendo (Downloadable) | Yes (Media3 `MediaSessionService`) | Yes (when downloaded) | Uses `OfflineMediaResolver` + stable cache keys across URL differences |
| Jamendo (Stream-only) | Yes (Media3 `MediaSessionService`) | No | `audiodownload_allowed = false`; download action hidden |
| Imported Local MP3 / M4A | Yes (Media3 `MediaSessionService`) | Yes | Stored in app-private `filesDir/imported_audio` |
| YouTube Videos | **No** | **No** | Visible in-app `WebView` only; excluded from mini-player, Downloads, and background service |

---

## Limits of YouTube Filtering & Recommendations

- **Shorts Filtering**: MixPocket filters `videoCategoryId=10` (Music), excludes explicit `#Shorts` / `#Reels` / `/shorts/` markers, and excludes clips `<= 35s` (or `<= 60s` without official music-upload cues). Because YouTube Data API v3 does not reliably label every Short, some unlabelled Shorts may still appear.
- **Compilation & Album Filtering**: `YouTubeUpNextEngine` rejects explicit `full album`, `jukebox`, `nonstop`, `megamix`, `compilation`, `all songs`, and `playlist` titles, as well as `>= 15 minute` videos with multi-track hints.
- **Same-Song Deduplication**: Normalized title matching strips upload/version labels (`Official Video`, `Lyrics`, `Cover`, `Remix`, `Slowed + Reverb`, etc.) while keeping meaningful title words so different songs sharing a word can still appear. If no different individual song is available, **Up next** displays `No similar songs found`.

---

## Fresh Clone Setup

### Prerequisites
- **JDK**: JDK 17 or JDK 21 (configured with `JavaVersion.VERSION_17`; verified with OpenJDK 21)
- **Android SDK**: `compileSdk = 36`, `minSdk = 26`, `targetSdk = 35`
- **Android Studio**: Ladybug or newer (or command-line Gradle wrapper `./gradlew`)

### 1. Configure Jamendo & YouTube Credentials (Optional)
`app/build.gradle.kts` reads credentials from environment variables or ignored root `.properties` files (checked in order: `jamendo.properties`, `youtube.properties`, `local.properties`):

| Service | Environment Variable | Properties Key | Example File |
| --- | --- | --- | --- |
| Jamendo API v3.0 | `JAMENDO_CLIENT_ID` | `jamendo.clientId` | `jamendo.properties.example` |
| YouTube Data API v3 | `YOUTUBE_API_KEY` | `youtube.apiKey` | `youtube.properties.example` |

Example `jamendo.properties` (ignored by Git):
```properties
jamendo.clientId=YOUR_JAMENDO_CLIENT_ID
```

Example `youtube.properties` (ignored by Git):
```properties
youtube.apiKey=YOUR_YOUTUBE_DATA_API_V3_KEY
```

- If `YOUTUBE_API_KEY` is restricted to Android apps in Google Cloud Console, MixPocket automatically sends `X-Android-Package` (`com.loopharbor.music`) and `X-Android-Cert` (runtime signing SHA-1) on YouTube Data API requests.
- Without these keys, the built-in Demo catalog, local audio import, and playlists still work normally.

### 2. Configure Firebase Authentication & Cloud Firestore (Optional)
1. In the [Firebase Console](https://console.firebase.google.com/), register an Android app with package name **`com.loopharbor.music`**.
2. Download `google-services.json` and place it at `app/google-services.json` (ignored by Git).
3. In Firebase Console:
   - Open **Authentication -> Sign-in method** and enable **Email/Password**.
   - Open **Firestore Database** and create the default database in **Production mode**.
   - Open **Firestore Database -> Rules** and publish the owner-only rules from [firestore.rules](file:///Users/gautmakumar/Desktop/MixPocket/firestore.rules) (or run `firebase deploy --only firestore:rules`).

### 3. Build, Test, and Install
```bash
# Run JVM unit tests
./gradlew testDebugUnitTest

# Build debug APK
./gradlew assembleDebug

# Install or update on a connected Android phone via USB
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

---

## Built-in Demo Track Licenses and Sources

All 10 built-in demo tracks are openly licensed for streaming and offline downloading, with cover art bundled locally as Android vector drawables:

| ID | Title | Artist | Genre | Source | License |
| --- | --- | --- | --- | --- | --- |
| `carefree` | Carefree | Kevin MacLeod | Acoustic | Incompetech | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |
| `life_of_riley` | Life of Riley | Kevin MacLeod | Acoustic | Incompetech | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |
| `lobby_time` | Lobby Time | Kevin MacLeod | Jazz | Incompetech | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |
| `backed_vibes` | Backed Vibes Clean | Kevin MacLeod | Jazz | Incompetech | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |
| `fretless` | Fretless | Kevin MacLeod | Jazz | Incompetech | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |
| `floating_cities` | Floating Cities | Kevin MacLeod | Ambient | Incompetech | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |
| `deliberate_thought` | Deliberate Thought | Kevin MacLeod | Ambient | Incompetech | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |
| `impact_moderato` | Impact Moderato | Kevin MacLeod | Ambient | Incompetech | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |
| `space_jazz` | Space Jazz | Kevin MacLeod | Electronic | Incompetech | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |
| `harbor_pulse` | Harbor Pulse (Song 1) | Thomas Schuerger | Electronic | SoundHelix | [Free Demo Audio](https://www.soundhelix.com/audio-examples) |

---

## Verification Summary

- **Unit Tests**: 27/27 tests passing across 11 test suites (`CatalogRepositoryTest`, `ListeningSessionTrackerTest`, `RecommendationEngineTest`, `JamendoMapperTest`, `OfflineMediaResolverTest`, `AuthValidatorTest`, `YouTubeMapperTest`, `AndroidSigningCertHelperTest`, `LocalAudioImporterTest`, `YouTubeMusicFilterTest`, `YouTubeUpNextEngineTest`).
- **Physical Android Device Checks**:
  - Verified APK update installation (`adb install -r`), Jamendo search/download and offline lock-screen playback in Airplane Mode, and Library layout (empty, populated, large font scale, and system file picker launch).
  - Verified Firebase initialization, Email/Password authentication, profile/sync status, and owner-only Firestore security rules rejecting cross-account reads (`HTTP 403 PERMISSION_DENIED`).
  - Verified YouTube live debounced typing search, Android Sharesheet link sharing, Previous/Next controls, full-screen enter/exit (`onShowCustomView` / `onHideCustomView` + Back), and natural `ENDED` auto-next advancing to a different individual song with video and audio.
  - **Not automated via `adb`**: Interactive selection of a local MP3/M4A file inside the system file picker (format validation is covered by `LocalAudioImporterTest`) and natural `ENDED` auto-next *while full-screen remains active*.
