# Cinematic Scroll for Android

A native Kotlin app that turns a story into an upright scrolling MP4. Everything runs on the phone: there is no server, account or network code. It is separate from the web app in the folder above.

- How to use the app: [USER_GUIDE.md](USER_GUIDE.md)
- App ID: `com.senidu.cinematicscroll`
- Runs on Android 8 (API 26) and newer

## Build and test

You need JDK 21 and the Android SDK (platform 37.1, build-tools 36.0.0). Android Studio is not needed. `local.properties` tells Gradle where the SDK is and is not committed:

```
sdk.dir=/home/you/Android/Sdk
```

```bash
export JAVA_HOME=/usr/lib/jvm/java-21-temurin-jdk
./gradlew --offline testDebugUnitTest lintDebug assembleDebug
```

Leave out `--offline` the first time on a new computer, so that Gradle can download the libraries. The test APK is `app/build/outputs/apk/debug/app-debug.apk`, and the tests save pictures of the screens in `app/build/screenshots`.

The tests use the Android 14 image (`app/src/test/resources/robolectric.properties`). Changing that version causes a download of about 150 MB.

## Release

1. In `app/build.gradle.kts`, increase `versionCode` by 1 and set `versionName`. Android refuses an update without a higher `versionCode`.
2. Run the tests as above.
3. Run `./release.sh`. It works offline; give any Gradle option, such as `./release.sh --console=plain`, to go online.

The signed file is `app/build/outputs/apk/release/app-release.apk`.

### The signing key

The key is in `~/.config/cinematic-scroll/`: `release.jks` and `password`. `release.sh` reads both; set `CINEMATIC_KEYS` to use another folder.

- **Back up this folder.** Without it you can never update the installed app. Users would have to uninstall it and lose their data.
- Never commit, share or paste either file.
- Debug and release APKs have different keys, so one cannot be installed over the other.

### Install over Wi-Fi

Put only the APK in an empty folder, then run this and open `http://<laptop IP>:8766/` on the phone:

```bash
python3 -m http.server 8766 -d <folder>
```

## How the code is organised

All code is in `app/src/main/java/com/senidu/cinematicscroll`.

| File | Job |
|---|---|
| `Model.kt` | Data classes, fonts, looks, qualities, and timing maths |
| `Rich.kt` | Bold, italic and headings while typing; text and picture blocks |
| `Store.kt` | Saving stories and videos as files; backup and restore |
| `AppViewModel.kt` | The state of the screens and everything the user can do |
| `Exporter.kt` | Makes one video at a time, independent of the screens |
| `ExportService.kt` | Notifications, and permission to work in the background |
| `MainActivity.kt` | Connects the screens to file pickers, sharing and permissions |
| `render/StoryArt.kt` | Lays out and draws the story, for both the preview and the video |
| `render/VideoExporter.kt` | Runs the whole export |
| `render/FrameRenderer.kt` | Draws frames onto the encoder with the GPU |
| `render/SoundTrack.kt` | Decodes, repeats and encodes sound |
| `render/Mp4Output.kt` | Writes picture and sound into the MP4 |
| `render/Pictures.kt` | Shrinks, turns and caches photos |
| `ui/` | The Compose screens. They receive state and send actions back |

### How a video is made

1. `StoryArt` lays out the story at a fixed width of 720 units. Preview and video share it, so line breaks always match.
2. `FrameRenderer` paints the tall story in tiles of 1024 pixels and moves them up a little for every frame. Long stories therefore need little memory.
3. The phone's H.264 encoder compresses the frames, while `SoundTrack` makes AAC sound of the same length.
4. The file is written as `.part`, checked, and renamed when it is complete.

### Where data is stored

Inside the app's private folder:

```
projects/<id>/project.json    the story and its settings
projects/<id>/picture-…       its photos
projects/<id>/sound-…         its sound
videos/<id>.mp4, .json, .jpg  a video, its details and its card picture
```

A backup is a ZIP file with `stories/<id>/`, which holds the same files as `projects/<id>/`. Google's automatic backup leaves out the videos, because it allows only 25 MB.

## Good to know before changing things

- **Saved names:** the names of fonts, looks, qualities and styles are written into stories. Do not rename them. A removed name falls back to the default, as happened with the Siri font.
- **Sinhala letters** can be several characters. Use `letterEdge` in `Rich.kt` before splitting text, or letters break into pieces.
- **Text fields own their text** (`TextState`). Sending every letter through the app's state and back can lose letters.
- **Android 15 and newer** limit background video work to six hours a day. `ExportService.onTimeout` handles that.
- **Fonts:** check that the licence of each Sinhala font allows sharing it inside an app before you publish the app.

## What the tests do not cover

The real video and sound encoders exist only on a phone, so the tests replace them. After changing anything in `render/`, `Exporter.kt` or `ExportService.kt`, check on a phone: 720p and 1080p, with and without sound, with photos, with the screen off, and after swiping the app away.
