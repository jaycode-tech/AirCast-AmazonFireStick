# AirCast for Amazon Fire TV Stick

Native Android TV / Fire OS (API 28–30) receiver app that lets Apple and Android devices cast video, audio, photos, and screen mirroring to an Amazon Fire TV Stick over local Wi-Fi.

- **Apple AirPlay / RAOP**: Media URL casting, photo casting, FairPlay v3 + Ed25519 + AES-128-CTR/CBC H.264 screen mirroring, and AAC-ELD/AAC-LC audio playback.
- **Android Cast (DLNA / UPnP & DIAL)**: UPnP `MediaRenderer:1` (`AVTransport`, `RenderingControl`, `ConnectionManager`) with GENA eventing and DIAL discovery.

---

## Architecture

```mermaid
flowchart LR
    Apple["Apple Sender (AirPlay / RAOP)"] -->|"mDNS + RTSP 7000 / Mirror 7100 / RTP 7002-7003"| Native["C++ AirPlay Core + JNI"]
    Android["Android Sender (DLNA / UPnP / DIAL)"] -->|"SSDP 1900 / HTTP 49152 / DIAL 8008"| Dlna["jUPnP Renderer + Socket Transport"]
    Native --> Coord["PlaybackCoordinator"]
    Dlna --> Coord
    Coord --> Video["ExoPlayer (Media3) / SurfaceView Mirror"]
    Coord --> Audio["AirPlayAudioPlayer (MediaCodec + AudioTrack)"]
    Coord --> UI["Jetpack Compose TV UI"]
```

| Layer | Path | Responsibility |
| --- | --- | --- |
| **Native AirPlay Core** | `app/src/main/cpp/` | C/C++ RTSP/HTTP server (`7000`), mirror H.264 TCP receiver (`7100`), audio RTP (`7002`/`7003`), NTP timing (`7010`), FairPlay SAP, Monocypher Ed25519/X25519, AES-128-CTR/CBC, `bplist00` codec, JNI bridge |
| **AirPlay Adapter** | `app/src/main/java/com/aircast/firetv/airplay/` | Lifecycle & JNI callback bridge (`AirPlayManager`, `AirPlayCallback`) |
| **Discovery** | `app/src/main/java/com/aircast/firetv/discovery/` | NSD mDNS advertisement (`_airplay._tcp`, `_raop._tcp`) and stable hardware IDs (`MdnsAdvertiser`, `NetworkUtils`) |
| **Android Cast (DLNA/DIAL)** | `app/src/main/java/com/aircast/firetv/androidcast/` | jUPnP `MediaRenderer:1` (`UpnpMediaRenderer`, `DlnaRendererService`), raw-socket HTTP/1.1 + GENA transport (`SocketUpnpTransport`), `DialServer` (`8008`) |
| **Playback** | `app/src/main/java/com/aircast/firetv/playback/` | Unified `PlaybackCoordinator`, `ExoPlayerController` (MP4/MKV/WebM/HLS), `AirPlayAudioPlayer` (`MediaCodec` + `AudioTrack`) |
| **Service, Settings & UI** | `app/src/main/java/com/aircast/firetv/{service,settings,ui}/` | `CastForegroundService` with Wi-Fi multicast/wake locks, DataStore settings, Compose TV screens (`HomeScreen`, `PlayerScreen`, `MirrorSurfacePlayer`, `SettingsScreen`) |

---

## Setup & Build

Clone from `https://github.com/jaycode-tech/AirCast-AmazonFireStick.git` and run:

1. **Setup environment** (checks/installs JDK 17, Android SDK 34, Build Tools `34.0.0`, NDK `27.0.12077973`, CMake `3.22.1`, `adb`, Gradle wrapper, and writes `local.properties`):

```bash
./scripts/setup.sh
```

2. **Build the APK**:

```bash
./gradlew assembleDebug
```

Output APK: `app/build/outputs/apk/debug/app-debug.apk`

### Optional: Tests & Sideload

```bash
./gradlew testDebugUnitTest
adb connect <FIRE_TV_IP>:5555 && adb install -r app/build/outputs/apk/debug/app-debug.apk
```
