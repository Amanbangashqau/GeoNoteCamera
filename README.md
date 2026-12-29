# GeoNote Camera (first version, not yet compiled or tested)

Photo and video with a location/time stamp, OpenStreetMap inset, PDF reports.
Needs Android 10 or newer.

## Build with Android Studio
1. Unzip, then File > Open the `GeoNote` folder and let Gradle sync.
   If it asks for a Gradle wrapper or version, use 8.10.2.
2. Connect your phone with USB debugging on, then press Run.

## Build without a computer setup (GitHub)
Upload the folder's contents to a GitHub repository, including
`.github/workflows/build.yml`. Open Actions > Build APK, then download the
`GeoNote-debug` artifact.

## Before publishing
- Change `com.example.geonote` to your own package name.
- Check the name against Play Store listings and trademarks.
- Read the OpenStreetMap tile policy; heavy use needs a paid tile provider.
- Add a privacy policy (camera, microphone, location).

## Test first
Stamp orientation on front and back cameras, in preview, photo and video.
