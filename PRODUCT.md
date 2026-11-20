# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users
Primary user today is the developer, watching Twitch on a Panasonic Google TV (4K, 1920×1080 UI) from the couch with a D-pad remote. The app may become public later (Play Store), so it must stay understandable without explanation and avoid anything that only works for its author.

## Product Purpose
A third-party Twitch client for Android TV that gets from "turn on the TV" to "watching a followed streamer live" faster, with less delay and a better chat than the official TV app. Success: open the app, see who is live, press OK, and be watching at ~2 s latency with readable chat beside the video.

## Positioning
- **Low latency:** low-latency HLS playback settles at about 2 s behind live, close to the desktop experience.
- **Chat with third-party emotes:** IRC chat rendered beside the video with Twitch, BTTV, FFZ and 7TV emotes.
- **Speed and lightness:** no filler screens, recommendations or promos; the follow list is the home.

## Operating Context
- 10-foot UI, viewed from a sofa, controlled only with a D-pad remote (up/down/left/right, OK, back). No touch, no pointer, no keyboard.
- Sign-in uses the Twitch device-code flow: the TV shows a code and QR, the user approves on a phone at twitch.tv/activate.
- Playback works without an account; signing in adds the followed-channels list.
- On first launch the TV's own input app (`com.realtek.tv`) can keep focus; reopening fixes it.

## Capabilities and Constraints
- Stack: Kotlin, Jetpack Compose for TV, Media3/ExoPlayer; pure-Kotlin modules `:stream`, `:chat`, `:emotes`, `:api`.
- Screens today: Login (device code + QR), Following (live cards with thumbnail/title/game/viewers, then offline channels), Player (video + chat).
- Performance: busy chats (~9–21 msg/s) push CPU to ~133% and cause jank; the UI must not add rendering cost to the player/chat path.
- UI language: Spanish.
- Twitch developer rules: the registered app name may not contain "Twitch". The public product name is undecided.
- Data available from Helix: channel login/display name, avatar, live title, game/category, viewer count, stream thumbnail, start time.

## Brand Commitments
None yet. Product name undecided; must not imply it is an official Twitch product or reuse Twitch's logo.

## Evidence on Hand
Real followed channels for the current account (13 at time of writing). No users, reviews, or metrics beyond the author's perf traces (`traces/`, gitignored). Do not invent user counts or testimonials.

## Product Principles
1. Live first: the fastest path is always to whoever is live right now.
2. The video is the product; chrome gets out of the way the moment playback starts.
3. Every screen must be fully drivable and legible from a sofa with a D-pad.
4. Lightness is a feature: no screen, animation, or effect that costs playback or chat performance.

## Accessibility & Inclusion
TV-distance legibility (the UI renders at about 2x density, so 13 sp is the floor for secondary text and 16 sp or more for names and labels; bigger than that makes the UI feel bloated), obvious focus state on every focusable element, and overscan-safe margins.
