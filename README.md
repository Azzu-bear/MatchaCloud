# Matcha Cloud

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
- The speaker name is `SPEAKER_NAME` in `ReceiverService.java`.

## Building

Needs Homebrew's `openjdk@17` and `android-commandlinetools` (build-tools 34.0.0, platform 34). No Gradle.

```bash
./airplay/build.sh   # -> airplay/MatchaCloud.apk
./tiles/build.sh     # -> tiles/PitWallTiles.apk
```

Both sign with `tiles/pitwall.keystore`, which is **not in git**. Keep a backup: an update to the
installed apps must be signed with the same key, or the old app has to be uninstalled first.

Install over ADB (ADB debugging on, in Settings › My Fire TV › Developer Options):

```bash
adb connect <stick-ip>:5555
adb push airplay/MatchaCloud.apk /data/local/tmp/pp.apk
adb shell pm install -r /data/local/tmp/pp.apk
```

## Credits

- [dumbtv](https://github.com/humblemuzzu/dumbtv) for the cleanup and the launcher.
- [shairport-sync](https://github.com/mikebrady/shairport-sync) as the reference for how AirPlay 1 works, and the source of the
  publicly known AirPort Express key used to answer the iPhone's challenge.
- [LRCLIB](https://lrclib.net) for time-synced lyrics.
