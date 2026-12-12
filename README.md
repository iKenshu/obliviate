<h1 align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/brand/obliviate-horizontal.svg">
    <img src="docs/brand/obliviate-horizontal-dark.svg" alt="Obliviate" height="72">
  </picture>
</h1>

<p align="center"><b>Twitch on your TV, without the interruptions.</b><br>
Open the app, press OK and watch the stream with chat beside it. All from the remote.</p>

<p align="center"><img src="docs/screenshots/home.png" alt="Obliviate: followed channels that are live" width="860"></p>

<p align="center">Android TV · Kotlin · Compose for TV · Built for the D-pad · English and Spanish UI</p>

---

## Why Obliviate

- **Streams without ads.** During an ad break the app plays the channel's live stream instead of the ad, so the video keeps running.
- **Low latency.** You're a couple of seconds behind the streamer, so chat and stream stay in step.
- **A full chat, not just a viewer.** Twitch, 7TV, BTTV and FFZ emotes plus all their badges. Type with the remote or dictate by voice, and mix in the YouTube chat when the channel also streams there.
- **Made for the couch.** Text readable from 10 feet, visible focus everywhere and navigation with the D-pad only. No mouse, no keyboard.
- **Light.** Built so the player and chat don't drag on a modest TV.

## What you can do

- **Home:** your followed channels that are live, "Popular on Twitch" below and offline channels in a side rail.
- **TV home screen:** followed channels that are live and unfinished VODs as cards, on launchers that show Android TV channels (Android 8+). Many third-party launchers don't.
- **Alerts:** a discreet card when a channel you follow goes live while you're using the app. You can silence a channel from its page.
- **Switch channels** without leaving the video: press Left while the controls are hidden and pick another followed channel that is live, with a live video and sound preview.
- **Channel search** with the D-pad.
- **Clips** of any channel, most viewed first.
- **Quality selector**. HEVC/AV1 renditions are requested on TVs that decode them in hardware; Twitch only serves 1440p and above to a logged-in web session, so anonymous playback tops out at 1080p.
- **Sleep timer** that leaves the app after 15–90 minutes.
- **Live streams** with live chat: link previews, inline GIFs and highlights for subs, gifts, raids, first messages and Shared Chat.
- **VODs** with chat replayed in sync, chapters and a focusable timeline.
- **Your language.** The app follows the TV's language (English or Spanish) and you can switch it in Settings.
- **Sign-in** with a code and QR from your phone, no typing passwords on the TV. Video works without an account; signing in adds your followed channels and lets you write in chat.

> **Disclaimer:** independent project, not affiliated with Twitch Interactive, Inc. "Twitch" is a trademark of its owner. The app skips stitched ads by using a backup playlist, which may go against Twitch's terms of service: use it at your own risk.

---

## Install

On your Android TV, install the [Downloader](https://www.aftvnews.com/downloader/) app, allow it to install unknown apps, and enter the code **9055834**, or this address:

```
https://github.com/iKenshu/obliviate/releases/latest/download/obliviate.apk
```

The app checks GitHub Releases for new versions and offers to update itself.

---

## For developers

### Tests

```bash
./gradlew :chat:test :emotes:test :stream:test :api:test    # offline, run on the JVM in seconds
./gradlew :chat:test :emotes:test :stream:test -PliveTests  # + against real Twitch, 7TV, BTTV and FFZ
```

`-Pchannel=<login>` picks the live channel for the `:stream` tests (default `ohnepixel`).

### Structure

| Module | Type | Contents |
|---|---|---|
| `chat` | Kotlin/JVM | IRCv3 parser, `TwitchChatClient` (IRC over WebSocket, reconnect with backoff), recent history, highlights, links, VOD chat |
| `emotes` | Kotlin/JVM | 7TV, BTTV and FFZ clients, third-party badges, `EmoteRepository` (channel > global, 7TV > BTTV > FFZ), `MessageTokenizer` |
| `stream` | Kotlin/JVM | GQL token + usher, `MasterPlaylist`, ad filtering (`AdPlaylistFilter`, `BackupPlaylist`), `LowLatencyPlaylist` |
| `api` | Kotlin/JVM | `HelixClient` (followed, live, search, videos, badges), `TwitchIdClient` (device code), `TwitchSession` |
| `app` | Android | Compose screens, per-feature ViewModels, images with Coil 3, `PerfMonitor` |

`chat`, `emotes`, `stream` and `api` don't depend on Android. More product context in [PRODUCT.md](PRODUCT.md); working conventions in [CLAUDE.md](CLAUDE.md).

### Performance

The rules applied, how to measure on a real TV with `scripts/perf.sh` and the verified results are in [docs/PERFORMANCE.md](docs/PERFORMANCE.md).

### Known limitations

- Latency: Twitch playlists carry no `EXT-X-SERVER-CONTROL` and ExoPlayer ignores `#EXT-X-TWITCH-PREFETCH`; real low latency (~2 s) would need support for those segments.
- Messages that arrive before the channel's emotes finish loading are not tokenized again (this also affects recent history).
- 7TV badges show up from each user's second message (they are looked up per user).
- No 7TV WebSocket (EventAPI): live emote changes don't show until the channel is reopened.
- FFZ effect modifiers (`ffzHyper`, `ffzSpin`…) are ignored.
- Home cards don't show the channel avatar.
- Animated WebP on Android 7–8 (API 24–27) is shown static.

## Contributing

Issues and pull requests are welcome. Before opening a PR, run the offline tests above.

## License

[MIT](LICENSE).
