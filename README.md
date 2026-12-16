# Matcha Cloud

[![CI](https://github.com/Azzu-bear/MatchaCloud/actions/workflows/ci.yml/badge.svg)](https://github.com/Azzu-bear/MatchaCloud/actions/workflows/ci.yml)

**Turn a Fire TV Stick into an AirPlay speaker with a screen.** Pick MatchaCloud in your iPhone's
AirPlay menu and the TV plays the music and shows what's playing, with synced karaoke lyrics.

Built for a Fire TV Stick (3rd gen, Fire OS 7.7.1.8), alongside a [dumbtv](https://github.com/humblemuzzu/dumbtv)
cleanup (ads and tracking off, dumbtv home as the launcher) and custom home-screen tiles.

<p align="center"><img src="docs/screenshots/matcha-cloud-bounce.gif" width="440" alt="Matcha Cloud playing on the TV, earphones bouncing to the beat"></p>

## Why Matcha Cloud

Playing music from your phone through the TV usually means Bluetooth: digging through settings,
pairing, re-pairing when it forgets, and a TV screen that shows nothing about what's playing.

Matcha Cloud skips all of that. The TV is already on your Wi-Fi, so it shows up in the iPhone's
AirPlay menu like any other speaker:

1. Play a song, in any app.
2. Tap AirPlay and choose **MatchaCloud**.
3. The TV wakes up and the player pops up, with the album art, the progress and synced karaoke
   lyrics, so everyone in the room can see what's playing and sing along.

No pairing and nothing to install on the phone. Just play, switch speaker, done.

## Screenshots

![Matcha Cloud with karaoke lyrics: the line being sung fills in green](docs/screenshots/matcha-cloud-lyrics.png)

Press Home while a song plays and a small now-playing card sits in the top-right corner of the home screen:

<p align="center"><img src="docs/screenshots/matcha-cloud-home-card.png" width="480" alt="Now-playing card: Auld Lang Syne by Mediaeval Baebes, with a progress bar"></p>

How the design evolved, from the first Ferrari-red version to matcha with clouds:

| First version | Now |
| --- | --- |
| ![First, Ferrari-red version](docs/screenshots/first-version-red.png) | ![Matcha green with clouds](docs/screenshots/matcha-cloud-playing.png) |

## What's here

| Folder | What it is |
| --- | --- |
| [`airplay/`](airplay) | **Matcha Cloud**: an AirPlay speaker app for the stick. Pick **MatchaCloud** in the iPhone's AirPlay menu and the TV plays the sound and shows a full-screen pocket-player with album art, progress, time-synced karaoke lyrics (from [LRCLIB](https://lrclib.net)) and remote control of the iPhone. |
| [`tiles/`](tiles) | **Pit Wall Tiles**: the code for an icon pack of "Glass" home-screen tiles, one per app, for dumbtv home. Other apps' icons are not included: put each app's icon in `tiles/icons/` before building. |
| [`config/`](config) | The dumbtv home settings in use: icon pack and app order. |
| [`docs/screenshots/`](docs/screenshots) | Screenshots taken from the stick. |

## Matcha Cloud (`airplay/`)

- AirPlay 1 (RAOP) receiver written from scratch: RTSP, RSA/AES session keys, RTP audio, its own Apple Lossless decoder (`Alac.java`, checked sample-for-sample against Apple's encoder by `test/AlacTest.java`), and DACP so the Fire TV remote controls the iPhone.
- Remote: OK = play/pause, ◀ ▶ = previous/next, ▲ ▼ = volume, ≡ = lyrics on/off.
- Lyrics appear only when LRCLIB has them for the song. Only the title, artist and album are sent.
- Pausing on the iPhone ends its AirPlay session; the player stays up (paused) for 10 minutes.
- Starts with the TV and after app updates, so the speaker is always listed.
- While a song is loaded and the home screen is in front, a small now-playing card sits in the top-right corner. It needs two permissions granted over ADB (see Install); without them it just stays hidden.
- The speaker name is `SPEAKER_NAME` in `ReceiverService.java`.

## How it works

```mermaid
flowchart LR
  subgraph PHONE["iPhone"]
    APP["Music app<br/>(any app)"]
    REM["DACP remote server"]
  end
  subgraph STICK["Fire TV Stick: Matcha Cloud"]
    ADV["ReceiverService<br/>mDNS: _raop._tcp"]
    RTSP["RaopServer session<br/>RTSP over TCP :5000"]
    RTP["PitWallRtp<br/>UDP audio"]
    CTL["PitWallCtl<br/>UDP control"]
    TIM["PitWallTiming<br/>UDP timing"]
    DEC["AES-CBC decrypt<br/>+ Alac decoder"]
    JB["AudioOut jitter buffer<br/>~1 s reserve, by sequence no."]
    OUT["PitWallAudio thread<br/>AudioTrack to TV speakers"]
    NP["NowPlaying<br/>title, art, progress, volume"]
    LY["Lyrics<br/>LRCLIB lookup"]
    UI["PlayerActivity + PlayerView<br/>player, lyrics, earphones"]
    DC["Dacp client"]
  end
  APP -- "finds the speaker" --> ADV
  APP -- "ANNOUNCE, SETUP, RECORD,<br/>SET_PARAMETER (metadata, art)" --> RTSP
  APP -- "encrypted ALAC packets" --> RTP
  APP <-- "clock sync" --> TIM
  RTP --> DEC --> JB --> OUT
  JB -. "missing packet" .-> CTL
  CTL -- "resend request" --> APP
  APP -- "resent packets" --> CTL --> DEC
  RTSP --> NP --> UI
  NP --> LY --> UI
  OUT -- "audible position,<br/>loudness" --> UI
  UI -- "remote button" --> DC -- "HTTP: play/pause,<br/>next, volume" --> REM
```

**One song, step by step**

1. `ReceiverService` advertises the stick over mDNS as an AirPlay 1 (RAOP) speaker, so it shows up in the iPhone's AirPlay menu.
2. The iPhone connects over RTSP. It proves the speaker is genuine with an `Apple-Challenge`, which the stick answers by signing with the AirPort Express key. In `ANNOUNCE` it sends the AES key for the audio, encrypted with that key's RSA public half; the stick decrypts it with RSA-OAEP.
3. `SETUP` opens three UDP sockets: audio, control (for resends) and timing. `RECORD` starts the stream.
4. Each audio packet is an RTP header plus 352 frames of ALAC, AES-CBC encrypted. The stick decrypts it, decodes it with its own ALAC decoder, and files it in the jitter buffer by sequence number.
5. The audio thread plays from the buffer in order, keeping about a second in reserve. A gap gets a resend request on the control channel. A packet that never arrives is played as 8 ms of silence so the timing holds, and drift is corrected one sample at a time.
6. `SET_PARAMETER` carries the title, artist, album, artwork, progress and volume. The title starts an LRCLIB lookup, and the lyrics follow the audio position actually leaving the TV, not the phone's clock.
7. Remote buttons go back to the iPhone as DACP HTTP requests, found through the `DACP-ID` and `Active-Remote` headers and the phone's own mDNS entry.

**Threads**

| Thread | Job |
| --- | --- |
| `PitWallRtsp` | One per connection: RTSP requests, keys, metadata |
| `PitWallRtp` | Receives audio packets, decrypts, decodes |
| `PitWallCtl` | Receives resent packets |
| `PitWallTiming` | Answers and sends timing (clock sync) packets |
| `PitWallAudio` | Feeds `AudioTrack` from the jitter buffer, measures loudness for the bounce |
| `PitWallLyrics` | Fetches lyrics, one request per song |
| UI thread | Draws the player at the display's frame rate |

## Building

Needs Homebrew's `openjdk@17` and `android-commandlinetools` (build-tools 34.0.0, platform 34). No Gradle.

```bash
./airplay/build.sh   # -> airplay/MatchaCloud.apk
./tiles/build.sh     # -> tiles/PitWallTiles.apk
```

If `JAVA_HOME` and `ANDROID_HOME` are already set (as on CI), those are used instead of Homebrew.

Both sign with `tiles/pitwall.keystore`, which is **not in git**. Its password isn't either: the
build reads it from `PITWALL_KS_PASS`, or from the macOS Keychain item `matchacloud-signing`. Without it, the first build makes a
throwaway key in `tiles/debug.keystore`, so a fresh clone still builds. An app that is already
installed only takes updates signed with the same key, so keep a backup of yours.

Test the ALAC decoder against Apple's own encoder (macOS only, needs `afconvert`):

```bash
./airplay/test/run.sh   # PASS: every sample matches
```

CI runs that test on macOS and builds the APK on every push. Each run's **Artifacts** section has
`MatchaCloud-test-signed`, an APK signed with a throwaway key. It installs on a stick that doesn't
have Matcha Cloud yet; to replace an install signed with another key, uninstall that one first.

Install over ADB (ADB debugging on, in Settings › My Fire TV › Developer Options):

```bash
adb connect <stick-ip>:5555
adb push airplay/MatchaCloud.apk /data/local/tmp/pp.apk
adb shell pm install -r /data/local/tmp/pp.apk
```

For the home-screen card, let Matcha Cloud draw over other apps and see which app is in front:

```bash
adb shell appops set tv.pitwall.player SYSTEM_ALERT_WINDOW allow
adb shell appops set tv.pitwall.player GET_USAGE_STATS allow
```

## Credits

- [dumbtv](https://github.com/humblemuzzu/dumbtv) for the cleanup and the launcher.
- [shairport-sync](https://github.com/mikebrady/shairport-sync) as the reference for how AirPlay 1 works, and the source of the
  publicly known AirPort Express key used to answer the iPhone's challenge.
- [LRCLIB](https://lrclib.net) for time-synced lyrics.

## License

[MIT](LICENSE).
