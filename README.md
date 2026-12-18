# PureTV

A clean home screen for Android TV and Fire TV.

A popular show becomes the wallpaper, in the Indian languages you pick. Your apps sit in one quiet grid. Live TV is a tap away. No sponsored rows, no banners, no promoted apps.

[Download the latest release](https://github.com/isamyadeep/puretv/releases/latest)

![PureTV home screen](site/assets/home.webp)

## What you get

**A wallpaper worth leaving on.** The home screen fills with a still from a popular show, picked from the languages you watch, with its rating. Like a title to keep it, dislike one and it never comes back.

**Your grid, your order.** Apps are laid out six per row. Hold the Menu key and the grid enters edit mode: the D-pad moves an app, OK hides it, Back saves. Hidden apps wait in a section at the bottom of the list until you bring one back.

**Live TV with any language.** Channel tiles with logos, sourced from iptv-org by language, country or category. Add your own M3U or M3U8 playlist with a URL. Streams open in VLC.

**A quiet top bar.** Greeting, clock, network name, and four controls: Inputs, Wi-Fi, Live TV and Settings.

| Home | Edit mode | Live TV |
|---|---|---|
| ![Home](site/assets/home_2.webp) | ![Edit mode](site/assets/edit_home.webp) | ![Live TV](site/assets/live_tv.webp) |

## Requirements

- Android 9 (API 28) or later. Tested on Android 9 and Fire OS 7.
- VLC, if you want Live TV playback.
- A free [TMDB](https://www.themoviedb.org/settings/api) API key for the wallpaper. An [OMDb](https://www.omdbapi.com/apikey.aspx) key is optional and adds IMDb scores.

## Install

Sideload the APK — with the Downloader app on a Fire TV, or over ADB:

```sh
adb install PureTV-2.2.apk
```

On a Fire TV, allow apps from unknown sources first.

### Fire TV Stick

Fire OS will not hand Home to a third-party launcher, so PureTV covers the stock one instead. Two steps, both on its setup screen:

1. **Usage Access** — tap to grant.
2. **Home watcher** — tap to start.

Then open PureTV once and it answers the home button.

## Build

You need JDK 17 and Android SDK platform 34 with build-tools 34.

```sh
cd launcher
./gradlew :app:assembleOpenDebug
```

The APK lands in `launcher/app/build/outputs/apk/open/debug/app-open-debug.apk`.

## Sources

Live TV playlists come from [iptv-org](https://github.com/iptv-org/iptv) and [Free-TV](https://github.com/Free-TV/IPTV), or from a URL you add. Artwork and scores come from TMDB, and IMDb scores from OMDb, each with your own key.

PureTV is not affiliated with TMDB, OMDb, iptv-org, Free-TV or any channel listed here. Channel names belong to their owners.
