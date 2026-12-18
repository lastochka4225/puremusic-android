# PureMusic Android

An open-source Android port of the PureMusic / Plastinka («Н.Музыка») music player, written from scratch in Kotlin with Jetpack Compose, Room and Media3.

## Current status

The current APK is **0.1.25** (versionCode 26, `applicationId = "com.salt.music"`). It is a **local-first player** with on-device analysis, creative tools (styles, mashup editor, live covers) and optional online sources; 133 JVM unit tests cover the pure-Kotlin logic. It is a functional build, not yet full parity with the iOS project.

Implemented:

- Material 3 dark UI with tabs **Главная · Поиск · Моё · Настройки** and a persistent mini-player
- iOS-inspired dark UI matching the original screenshots: pure black background, large bold headings, grouped #1C1C1E cards, coloured gradient playlist covers with concentric rings for missing artwork, floating icon-only bottom navigation pill, glass mini-player pill with progress line, scene-tinted Now Playing with large artwork, white play button, bottom tiles (Текст / Очередь / Эквалайзер / Радио), album/artist/library hero cards and green iOS-style switches in Settings
- Real backdrop blur (liquid glass) implemented directly with Compose `GraphicsLayer` + Android `RenderEffect`: tab content is recorded into a graphics layer (`Modifier.drawWithContent`), and the floating bottom navigation pill + mini-player re-draw that layer shifted into place under `RenderEffect.createBlurEffect(34 dp)` with a 42% graphite scrim, white specular top gradient and hairline border; Android 12+ gets live blurred scrolling content, older versions use a semi-opaque fallback
- Settings reorganized into compact collapsible groups with grey section headers, dark rounded cards, grey value rows with chevrons and green switches: Плеер, Библиотека, Анализ аудио, Подкасты, Статистика, Онлайн-источники, Кэш потока, О приложении
- Adaptive launcher icon (yellow vinyl record + music note on dark background) for regular and round icons
- Import of local audio (MP3, M4A/AAC, FLAC, WAV, Opus, …) through Android's Storage Access Framework, including opening audio files from other apps
- Room library (schema v10, migrations v1→v10): tracks, favorites, play counts, playlists, playlist entries, analyses, play events and playback progress
- Metadata extraction with `MediaMetadataRetriever`: title/artist/album/duration/size and embedded cover art (cached locally, downsampled for lists and Now Playing)
- Automatic cover loading for missing artwork: background fetch via Deezer search (iTunes Search fallback), conservative title/artist matching, image validation, saved to files/covers; Settings → Обложки toggle and batch «Загрузить недостающие обложки»
- Filename fallback: `Artist - Title` parsing and cleanup of noise suffixes such as `(Official Video)` / `[HD]`
- Fuzzy local search: RU↔EN transliteration, QWERTY↔ЙЦУКЕН layout switching, Damerau-Levenshtein typo tolerance, relevance ranking
- Sorting by date, title, artist and duration; favorites filter; metadata editing; removal from library (the audio file is not deleted)
- Album and artist grouping in the library (case-insensitive grouping, fallback for unknown metadata) with detail screens and play-all
- Playlists: create, add/remove tracks, play a playlist
- Queue management: play album/filtered list from a position, play next, add to queue, remove queue items from Now Playing, save the local part of the queue as a playlist, shuffle, repeat all/one
- Full Now Playing screen with seek bar, queue, artwork placeholders
- Live cover animations («Живая обложка»): Выключено / Дыхание / Ореол / Пульс / Рябь / Спектр / Волна / Аура / Винил / Авто с ползунком силы; обложка реагирует на звук (meter bass/low/mid/high из DSP-цепочки), выбор стиля и сила сохраняются, переключатель — плашка под обложкой в плеере
- Local recommendations: deterministic «На каждый день» playlist and artist-aware «Моя волна»; «Настроить» on the Home card opens mood presets (Сбалансированное, Спокойное, Светлое, Энергичное, Грустное, Ночное, Новое, Знакомое) as picture cards — «Применить» saves the mood, rebuilds the wave and starts playback immediately, «Сбросить» returns to the neutral mood; scoring weights tempo (BPM), energy (LUFS), valence (major/minor key) and novelty (liked/played). The «Радио» tile in Now Playing starts «Моя волна». The Home card background has a slowly drifting golden sheen that becomes brighter and faster while music plays, following bass/mids/highs through the same audio meter as the live covers (static when animations are off or battery saver is on). The Now Playing window is edge-to-edge: its scene gradient extends behind the status and navigation bars (transparent bars, white icons) instead of leaving a black band on top
- Real-time 10-band DSP equalizer implemented as a Media3 `AudioProcessor` (peaking biquads, Q≈1.4, preamp, soft clamp), with presets (Плоский, Басы, Тёплый, Вокал, Рок, Электроника) and persisted settings; wired into ExoPlayer via a custom renderers factory
- Equalizer dialog redesigned as a compact tabbed sheet: fixed header + live curve graph, tabs «Полосы» (preamp, presets, 10 inline sliders, auto-preamp/reset), «Звук» (profiles, auto-switch, limiter/crossfeed/maximizer/tone compensation toggles, copy to custom), «AutoEQ» (file import, online catalog, device model) and «Вкус» (5 axes + A/B calibration), with a bounded scroll area
- 5-axis taste curve (Басы / Теплота / Присутствие / Высокие / Воздух, ±6 дБ) mapped onto the 10 bands, shown in the graph as effective gains, persisted per profile and reset by profile reset/AutoEQ import
- Blind A/B taste calibration dialog: up to 10 comparisons (±3 dB probes per axis, randomized A/B order), preview switches the DSP live, result is applied to the active profile on completion and restored on cancel
- Peak limiter after EQ/preamp (threshold −1 dBFS, instant attack, ~120 ms release envelope) with a per-profile toggle in the equalizer dialog; no inter-sample lookahead
- Headphone crossfeed (25% L/R blend, per-profile toggle, persisted) in the DSP chain
- 3-band «Louder» maximizer: one-pole split into bass (<150 Hz, +4 dB), mid (+0.8 dB) and treble (>4 kHz, +3 dB) before the limiter, per-profile toggle and persistence
- Per-output EQ profiles (Наушники, Колонка, Машина, Пользовательский) with independent settings and automatic profile switching when headphones/Bluetooth/USB audio are connected or removed
- AutoEQ import: choose an AutoEQ `ParametricEQ.txt` file from device storage; PK/LSC/HSC filters (and Preamp) are parsed, their combined magnitude response is sampled at the 10 fixed band frequencies and applied to the active EQ profile as an approximation (no AutoEQ/RTINGS dataset is bundled)
- Online AutoEQ catalog search inside the equalizer dialog: searches the 6000+ recommended models from the MIT-licensed jaakkopasanen/AutoEq GitHub repository, caches the list locally, downloads the selected `ParametricEQ.txt` and applies it to the active profile
- Automatic headphone/device detection for AutoEQ: connected wired/USB/Bluetooth output product name (from AudioDeviceInfo) is used as the catalog query automatically; generic names like “Wired Headset” are ignored and the field stays editable
- Internet Archive online search and direct streaming playback (public metadata API; object license links are shown) — the source client stays in `source/InternetArchiveSource.kt`, but its tab in Search was replaced by the dedicated «Яндекс Музыка» tab
- Dedicated «Яндекс Музыка» search tab (replaces Internet Archive in the chip row): with an OAuth token set in Settings (a token can be obtained via https://ym-token.marshal.dev/) it first loads «Мне нравится» (`account/status` → `users/{uid}/likes/tracks` → `tracks?track-ids=…` in batches of 100, freshest likes first) and shows the liked tracks; typing 2+ characters switches the same tab to search results (`/search?type=track`). Playback resolves the stream through `tracks/{id}/download-info` and the download button saves the track into the library
- Jamendo API v3 search/streaming with your own `client_id`
- SoundCloud search/streaming with your own registered `client_id` (progressive MP3 preferred, HLS fallback; no web-key scraping)
- Yandex Music search/streaming with your own OAuth token (unofficial API; full tracks require Plus, otherwise preview-only error). A token can be obtained with the helper service at https://ym-token.marshal.dev/
- LRCLIB lyrics dialog with retry and local cache: synced lyrics highlight the active line, auto-scroll keeps it in view, tapping a line seeks to that moment; plain lyrics are shown as text; loading and error states
- Downloads of online audio streams into app-private storage (`files/downloads`) with progress, sanitized names and automatic addition to the local Room library; Internet Archive item downloads save every resolved audio file; unencrypted HLS playlists (master variant selection, EXT-X-MAP init segment + media segments) are downloaded and concatenated to `.m4a`/`.ts`/`.mp3`, encrypted HLS is rejected with a clear error
- On-device audio analysis for local tracks (library menu → «Анализ трека»): the whole file is decoded up to 20 minutes (~11 kHz streaming resample, progress reported in the dialog); BPM, key and Camelot code, RMS and peak levels, integrated LUFS (BS.1770 K-weighting, −70/−10 LU gating), approximate 4× oversampled true peak, beat grid with beat times, downbeat phase/meter/confidence from low-band energy, and 15-second energy sections; stored in Room v10
- Automatic background analysis: after import/app start the app analyses unanalysed local files one by one (remote URLs skipped; failures remembered for the session to avoid retry loops), with a toggle and queue status in Settings → «Анализ аудио»
- «Переанализировать все треки» button in Settings → «Анализ аудио»: re-runs analysis for every local track one by one with remaining/total progress and a final success/error summary; manual and automatic runs share a mutex and never overlap
- Analysis drives the UI: BPM/key badges in track rows, «Темп» library sorting, beat-grid-aligned crossfades, the Chopped & Screwed grid requirement and «Моя волна» mood scoring
- Listening journal (Room v5 `play_events`, 90-day retention) recording every track start; Settings shows plays over 7 days, daily activity, top artists and top tracks
- Share local/downloaded tracks through the Android share sheet (FileProvider for downloaded files) and export the original audio file to a user-chosen SAF location
- Share card generator: renders a 1080×1080 JPEG with artwork/placeholder, title, artist, album, BPM/key/podcast badges and PureMusic footer, served through FileProvider from the library track menu («Поделиться карточкой»)
- Collection share card: 1080×1080 library summary with track/liked/playlist counts, total duration and top artists; button in Settings
- Sleep timer: Off / 15 / 30 / 45 / 60 / 90 min in Settings, shows remaining time and pauses playback when it expires
- «На каждый день» (плейлист дня): план на 25 треков и до 100 минут из корзин «знакомые» (лайки и недавние прослушивания за 14 дней), «забытые» (не трогали 60+ дней) и «библиотека»; вчерашняя подборка не повторяется, «Обновить» уводит заменённые треки в конец, а порядок строит дуга энергии (тихо → пик на 60 % → тихо) с гармоническим порядком соседей по анализам (BPM, Camelot, энерго-секции). План хранится на день (текущий + предыдущий в prefs) и открывается с карточки «На каждый день» на Главной; «Слушать», «Перемешать» и запуск с любой строки
- «Сделать версию…» в плеере (стили трека): Nightcore, Sped up, Slowed + reverb, Daycore, Super slowed, Lo-fi, Vaporwave, 8D, Bass boosted, «Из другой комнаты» и Chopped & Screwed, с ползунком силы. Офлайн-рендер: MediaExtractor/MediaCodec → вариспид (пересэмплирование) → цепочка DSP (биквады, 8D-панорама с ITD и тенью головы, реверб по комнатам, wow/flutter, хорус, бит-краш, сатурация, треск, хвост реверба с затуханием, мягкий лимитер) → WAV PCM16 в `files/renders`; готовый трек добавляется в библиотеку как «Название (стиль)». Chopped & Screwed работает по сетке долей из свежего анализа: рубит последний такт каждой группы тактов, повторяет пару долей, дробит полу-доли (план реза и `ChopperEffect` с 240-кадровым рампом; `StyleChopTest`). «Минус» и «Акапелла» работают на стемах (см. ниже)
- HTDemucs v4 stem separation on device: «Разделить на стемы» in the style dialog cuts the track into drums, bass, other and vocals with the ONNX model via `onnxruntime-android` (7.8 s chunks, 25 % overlap-add, triangular window), writes WAV PCM16 44.1 kHz stems into an LRU cache and unlocks the «Минус» / «Акапелла» styles (vocals and music gains follow the intensity slider). The 158 MB ONNX export (MIT, StemSplit) is not bundled: Settings → «Стемы» downloads it on demand and verifies SHA-256; the same section shows the cache size and clears it, and shows separation progress with cancel. A 68-second track separated in about a minute on the X200 Pro
- «Миксап» (редактор миксапов): плитка «Миксап» в плеере — выбрать второй трек; интерактивный таймлайн по тактам (ручки длины, начала и конца клипа, −/+ такты), сдвиг тона ±3 полутона на слой (гранулярный питч-шифтер), 20-секундное превью в `files/mashup_preview` (MediaPlayer), сохранение/замена/загрузка/удаление проектов (JSON в prefs). Темп проекта — по первому треку (сетка из анализа, округление до 0.5 BPM), авто-подгонка varispeed ±16 % с учётом октавы, старт слоёв с первой доли (beatOffsetMs), гейны 0.90/0.85, фейды 20 мс / 2 с, мягкий лимитер; рендер WAV 48 кГц в `files/renders` и трек «A × B (миксап)» в библиотеке. `MashupTimeline`, `MashupPlanner` и `MashupRenderer` покрыты JVM-тестами
- Search history persisted locally (last 12 unique queries, shown as chips in Search when the field is empty, with clear action)
- Playback resume: progress is saved every ~3 seconds into Room v6 `playback_progress`; tapping a track resumes from the saved position (start/near-end ignored), and Home shows a «Продолжить» section with progress bars
- Queue persistence: current queue, index and position are saved as JSON and restored paused after the app process is recreated (not applied if the playback service already has an active queue)
- Shared streaming cache: HTTP/HLS playback goes through Media3 `CacheDataSource` with a process-wide 512 MB LRU `SimpleCache` in `files/stream_cache`; Settings shows cache size and allows clearing it
- Podcasts: manual track flag (Room v7 migration, included in JSON backup), «Подкасты» library filter with progress bars, and podcast controls in Now Playing — −15 s, +30 s and speed cycling 1× / 1.25× / 1.5× / 1.75× / 2× (reset to 1× for non-podcast playback)
- Podcast auto-classification threshold in Settings (Выкл / 15 / 20 / 30 / 45 / 60 мин, default 20): new imports and downloads longer than the threshold are marked as podcasts automatically, with a «Применить правило к библиотеке» action for existing local tracks
- Loudness normalization: Off / −14 dB / −11 dB modes in Settings; uses integrated LUFS (BS.1770) when available, falls back to analysed RMS; attenuation-only and recalculated per track via player volume
- Track transitions with real overlap: PlaybackService runs a second ExoPlayer for the next track and fades the outgoing/incoming decks (Off / 2 / 4 / 6 / 8 s, default 4 s). The next track is preloaded 700 ms before the fade, fade progress is driven by the primary deck's remaining time, the switch back to the primary happens at 90% of the fade with a 260 ms handoff, and alignment adapts to a 15 ms tolerance. The fade length snaps to downbeats (when downbeat confidence ≥ 0.15) or beats of the analysed grid, clamped to 1.5–15 s. The secondary deck uses a cloned EQ/DSP processor; normalization gain is shared via VolumeCoordinator
- Track-switch animation in Now Playing: the cover slides/fades in the queue direction (incoming 0.92→1, outgoing 0.96) and title/artist animate with it; the mini-player crossfades title/artist. An artwork decode cache (32 entries) plus preloading of the current/next/previous covers removes placeholder flicker on switch
- 120 Hz-ready rendering: `MainActivity` asks the system for the display's highest refresh rate (`preferredRefreshRate` on Android 11+, best matching-resolution mode below). Every custom animation (wave card glow, live covers, vinyl spin, meter-driven pulses) is advanced from `withFrameNanos` and reads its animated state only in the draw/layer phase, so it renders on each vsync without recomposition. The glass backdrop layer is re-recorded at most every ~14 ms (≈60 Hz) while the UI itself draws at full rate, and the home card animation pauses while full-screen dialogs/player cover it. Measured on vivo X200 Pro: UI thread renders at 120 Hz (8.3 ms vsync), animated Home ≈ 117–121 fps with ~1–2 % janky frames, Now Playing live cover ≈ 120 fps.
- Play/pause icon follows `playWhenReady`, so the button does not blink while a track is buffering
- Analysis includes integrated LUFS (K-weighting, 400 ms blocks, −70/−10 LU gating) and an approximate 4× linear-oversampled true peak, stored in Room v9 and shown in the analysis dialog
- JSON backup export/import for library metadata, favorites, play counts and playlists (SAF file picker)
- Background playback through Media3 `MediaSessionService` with media notification and lockscreen controls
  - The media notification uses `PureMusicNotificationProvider` (Media3 `DefaultMediaNotificationProvider`) with the monochrome `ic_stat_puremusic` small icon, a dedicated `puremusic_playback` channel and PUBLIC lock-screen visibility. That is the standard Android setup: on AOSP/Pixel the status bar draws the supplied small icon (tinted), and the system media control panel (Quick Settings, lock screen, notification shade) renders artwork, title, controls and seek bar from the `MediaSession`.
  - The launcher adaptive icon also ships a `<monochrome>` layer (`mipmap-anydpi-v33`), so Android 13+ themed ("simple") icons get the vinyl mark.
  - OEM overlays can ignore the small icon: vivo OriginOS paints its own "beautified" app icon in the notification bar and routes media onto its Origin Player / Atomic Island card, which only accepts packages from vivo's built-in list (`com.vivo.musicwidgetmix`; see `Settings.Secure music_app_white_list` for the non-island Origin Player list). For `dev.puremusic.android` the notification bar falls back to the generic Android icon and the island card does not appear; this cannot be changed from the app without a vivo whitelist entry.
  - Verified on vivo X200 Pro (OriginOS 17, `com.vivo.musicwidgetmix` 17.0.12.2): the island gate is the package name only. Because of that, **this build targets `applicationId = "com.salt.music"`** (Salt Player, present in vivo's built-in list) as the only package: OriginOS picks the app up as `MusicWidgetMix_MusicSource`, shows the status-bar Origin Island capsule and the expanded island / control-centre Origin Player card driven by the standard MediaSession (title, artist, progress, controls). The `dev.puremusic.android` package is no longer built or installed.
  - Music import: files picked with the system document picker keep a persistable URI permission, while files shared into the app (`ACTION_VIEW` / send intents) only receive a temporary grant — `LibraryRepository` copies such files into `files/imports/` so they stay playable after the process restarts (and removes the copy together with the track).

Still to implement for full parity:

- Bandcamp and YouTube/YouTube Music sources — Bandcamp has no public search API (original repo only references direct links and anti-bot challenges); YouTube has no official audio-only streaming API, so unofficial InnerTube extraction was not ported
- Encrypted HLS handling, quality selection, WebM/HLS repacking, Opus/CAF-style storage policy and storage budget
- Offline bundled AutoEQ/RTINGS catalog (online AutoEq GitHub search is implemented), Koyama line search / Gaussian-process taste fitting, true-peak lookahead limiter (analysis only estimates true peak)
- Mashup project export/import file, sub-bar clip trimming and live preview while the mix plays; stem presets («Минус» / «Акапелла») inside the mashup editor
- Stem separation for streamed/online tracks (local library files only for now) and a stem mixer / stem playback UI
- Word-level karaoke, manual lyrics timing offset and user-supplied lyrics files; per-track live cover profiles/palette options and iOS-exact live cover styling
- Audio recognition service (ShazamKit replacement), swipe mark-played actions, M4A/AAC transcode export
- Quick Settings tile / widget for recognition, Android Auto browse tree, library snapshots and full music-folder backup

See [docs/PORT_STATUS.md](docs/PORT_STATUS.md) for the detailed checklist.

## Architecture

```
app/src/main/java/dev/puremusic/android/
  MainActivity.kt          Compose entry point, notification permission, shared audio file intake
  AppViewModel.kt          Single composition root for library, playback, analysis and creative tools
  analysis/                PCM decode and full-track analysis (BPM, key, LUFS, true peak, beat grid, downbeats)
  audio/                   Offline renderers: track styles + DSP chain, granular pitch shifter, mashup renderer
  data/                    Room database v10 + migrations, repository, metadata, backup, covers, downloads
  domain/                  Pure Kotlin logic: search, groups, queue tools, recommendations, daily wave, wave mood,
                           analysis queue, transitions, lyrics, podcasts, live cover meter, styles, mashup, stats
  playback/                Media3 MediaSessionService (dual-deck crossfade), MediaController connection, DSP EQ,
                           live cover audio processor, stream cache, notification provider
  source/                  Internet Archive, Jamendo, SoundCloud, Yandex Music, LRCLIB lyrics, AutoEQ catalog
  ui/                      Compose theme, screens, dialogs, glass/blur surfaces, artwork and live covers
```

Pure logic (search, metadata parsing, formatting, backup encoding, recommendations, styles, mashup, analysis) is unit-tested under `app/src/test` (33 test classes, 133 tests).

## Build

Requirements: JDK 17+ (JDK 21 works), Android SDK Platform 35, Gradle 8/9 with Android Gradle Plugin 8.7+.

```bash
gradle :app:testDebugUnitTest :app:assembleDebug
```

Run from the repository root (it is the Android project directory).

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

On the AndroidHarness phone the build uses the on-device toolchain flags:

```bash
export ANDROID_HOME="$HOME/android-sdk"
gradle :app:testDebugUnitTest :app:assembleDebug \
  -Pandroid.aapt2FromMavenOverride="$(readlink -f "$PREFIX/bin/aapt2")" \
  -Pkotlin.compiler.execution.strategy=in-process \
  -Djava.io.tmpdir="$HARNESS_SCRATCH/tmp" -Dorg.sqlite.tmpdir="$HARNESS_SCRATCH/tmp"
```

`local.properties` is machine-specific and git-ignored.

### Release build

Release signing reads `PUREMUSIC_KEYSTORE`, `PUREMUSIC_KS_PASS` and `PUREMUSIC_KS_ALIAS` (default `release`) from the environment — no keystore or password is stored in the repository. With the same on-device flags:

```bash
PUREMUSIC_KEYSTORE=$HOME/.android/release.jks \
PUREMUSIC_KS_PASS="$(cat $HOME/.android/release.pass)" \
PUREMUSIC_KS_ALIAS=release \
gradle :app:assembleRelease \
  -Pandroid.aapt2FromMavenOverride="$(readlink -f "$PREFIX/bin/aapt2")" \
  -Pkotlin.compiler.execution.strategy=in-process \
  -Djava.io.tmpdir="$HARNESS_SCRATCH/tmp"
```

The signed APK is written to `app/build/outputs/apk/release/app-release.apk` (ARM-only: arm64-v8a + armeabi-v7a, about 46 MB). Version 0.1.25 was published as GitHub Release `v0.1.25`.

## Privacy

Local library playback, analysis and creative rendering work fully offline. Online features make direct HTTPS requests only when you use them: the built-in providers contact `archive.org`, `lrclib.net`, `api.deezer.com`, `itunes.apple.com`, `api.jamendo.com`, `api.soundcloud.com`, `api.music.yandex.net`, GitHub for the AutoEQ catalog, and Hugging Face (`huggingface.co`) when you download the optional HTDemucs model. Provider credentials you enter in Settings (Jamendo `client_id`, SoundCloud `client_id`, Yandex OAuth token) are stored only in the app's local preferences and are sent only to that provider. No accounts, tokens or provider credentials are reused from the original iOS project. Backups, exports and rendered tracks are written only to locations you choose or to the app's private storage.

## License and provenance

The new Android implementation is licensed under **Apache License 2.0** (see [LICENSE](LICENSE)). The upstream `illaitar/puremusicios` repository has no LICENSE file; the derivative status of this port relies on permission from the copyright holder, as confirmed for this project. Third-party dependencies remain under their own licenses (see [NOTICE](NOTICE)).
