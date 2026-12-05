# Research Notes

## Queries Executed
1. `com.google.android.gms play-services-cast-framework latest version maven androidx mediarouter`
2. `Google Cast SDK Android CastContext OptionsProvider MediaRouteButton setup`
3. `android media audiofx PresetReverb MediaPlayer attachAuxEffect audioSessionId`

## Key Findings & Source URLs
- **Google Cast SDK & AndroidX MediaRouter**
  - Compatible Maven coordinates for `compileSdk = 35` / AGP `8.7.3`: `com.google.android.gms:play-services-cast-framework:21.5.0` and `androidx.mediarouter:mediarouter:1.7.0` (23.0.0 / 1.9.0 require compileSdk 36-37 and AGP 8.9.1+/9.1+).
  - Setup requires:
    1. `OptionsProvider` implementation returning `CastOptions.Builder().setReceiverApplicationId(...).build()` (Default Media Receiver ID `"CC1AD845"` or custom app ID).
    2. `<meta-data android:name="com.google.android.gms.cast.framework.OPTIONS_PROVIDER_CLASS_NAME" android:value="..." />` inside `<application>` in `AndroidManifest.xml`.
    3. `CastContext.getSharedInstance(context, executor)` / `CastContext.getSharedInstance(context)` + `CastButtonFactory.setUpMediaRouteButton(applicationContext, mediaRouteButton)` with `androidx.mediarouter.app.MediaRouteButton`, plus AppCompat-derived activity theme (`Theme.AppCompat.*`) for `MediaRouteChooserDialog` / `MediaRouteControllerDialog`.
  - Source URLs:
    - AndroidX MediaRouter release notes: https://developer.android.com/jetpack/androidx/releases/mediarouter
    - Google Cast Android Sender setup: https://developers.google.com/cast/docs/android_sender/integrate
    - Maven Repository `play-services-cast-framework` 23.0.0: https://mvnrepository.com/artifact/com.google.android.gms/play-services-cast-framework

- **Android PresetReverb AudioEffect**
  - `android.media.audiofx.PresetReverb` is an auxiliary (`Aux`) effect and must be instantiated on audio session `0` (`PresetReverb(0, 0)`), not a player session ID.
  - Presets available natively: `PRESET_NONE`, `PRESET_SMALLROOM`, `PRESET_MEDIUMROOM`, `PRESET_LARGEROOM`, `PRESET_MEDIUMHALL`, `PRESET_LARGEHALL`, `PRESET_PLATE`.
  - When routing an app `MediaPlayer`, attach via `mediaPlayer.attachAuxEffect(reverb.id)` and `mediaPlayer.setAuxEffectSendLevel(level)` (must be > 0f to apply effect). Requires `MODIFY_AUDIO_SETTINGS` permission in `AndroidManifest.xml`.
  - Source URLs:
    - Android `PresetReverb` documentation: https://developer.android.com/reference/android/media/audiofx/PresetReverb
    - MediaPlayer `attachAuxEffect`: https://developer.android.com/reference/android/media/MediaPlayer#attachAuxEffect(int)

## Verification Date & Freshness Verdict
- **Date Checked**: 2026-12-05
- **Freshness Verdict**: Current (within 12 months; AndroidX MediaRouter 1.9.0 / Play Services Cast Framework 23.0.0 and Android SDK `PresetReverb` APIs verified).
