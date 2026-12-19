# Статус реализации и план

Обозначения: ✅ реализовано и проверено · 🟡 частично · ⬜ запланировано.

Срез: Android **0.1.36** (versionCode 37, `applicationId = "com.salt.music"`), 207 JVM-тестов. Обновлено 2026-12-19 после раундов 0.1.21–0.1.36 (стемы, блик волны, 120 Гц, статус-бар в плеере, импорт папки, проверка обновлений, свайпы в плеере, поиск исполнителей/альбомов Яндекса, скачивание выбором/альбомом, бесконечная «Моя волна» с разнообразием и учётом пропусков, массовые операции, обновление внутри приложения).

## 1. Library and files
- ✅ SAF import of local audio + persistable URI permission
- ✅ Folder import via `OpenDocumentTree`: recursive tree scan (DocumentFile), progress with cancel, persisted tree permission (files read in place, no copy), audio detection by mime/extension, hidden folders skipped; short clips (< 30 s) and duplicates (same URI or same title+artist+duration ±2 s) are skipped both for files and folders
- ✅ Open audio from other apps (`ACTION_VIEW`, singleTop + onNewIntent); files that arrive with only a temporary grant are copied into `files/imports/` so they stay playable after restart, and removed together with the track
- ✅ Room library, migrations v1→v2→v3→v4→v5→v6→v7→v8→v9→v10, exported schema
- ✅ Title/artist/album/duration/size metadata, filename parsing
- ✅ Embedded cover extraction and cached downsample display (LruCache of decoded bitmaps + neighbour preload)
- ✅ Auto cover loading from Deezer/iTunes with strict matching, background worker and manual batch fetch
- ✅ Bulk selection in «Моё» (all/liked/podcasts lists, album & artist detail, playlist detail): «Выбрать» turns on checkboxes (with «Все»/«Снять»/«Отмена»), then mass actions: «В очередь», «В плейлист» (pick from dialog), «В избранное»/«Из избранного», «Удалить» (in a playlist — «Убрать из плейлиста») with confirmation; imported copies, analysis and progress rows removed together. Repository: `setLiked`, `addToPlaylistMany`, `deleteTracks`; pure selection helpers in `TrackSelection` (`TrackSelectionTest`). In the «Моё» list «Выбрать» sits in the sort row (no separate empty row); the duplicate «Мне нравится» card and the «Слушать» button were removed (liked filter stays as the «Нравится» chip, playback via the wave card and track tap)
- ✅ Favorites, filtering, sorting, metadata editing, library deletion
- ✅ Album and artist grouping with detail screens (case-insensitive grouping, play all, queue/like/playlist actions); groups by the primary artist (first credit before comma/feat/&), so featured artists («MACAN, Jakone») no longer split one album into several groups; downloaded Yandex albums store the album artist on every track
- ✅ Adaptive launcher icon (vinyl + music note), monochrome layer for Android 13+
- ✅ Playlists create/add/remove/delete/play
- ✅ JSON backup export+import (metadata, favorites, playlists, podcast flag); «Экспорт» of the original file via SAF, «Поделиться» via FileProvider
- ⬜ Library snapshots and full music-folder backup

## 2. Playback and queue
- ✅ Media3 ExoPlayer + MediaSessionService, notification/lockscreen controls
- ✅ Queue with start index, play next, add to queue, remove item, save queue as playlist, shuffle, repeat all/one
- ✅ Full Now Playing screen with seek, queue, mini-player
- ✅ Playback progress persistence (Room v6) + resume-on-play, Home «Продолжить» section with progress bars
- ✅ Play counts and local listening journal (play_events, 90-day retention); Settings shows 7-day stats, daily activity and top artists/tracks
- ✅ LRCLIB lyrics dialog with retry, local cache and synced highlighting: the active line is highlighted, auto-scroll keeps it three lines below the top, tapping a line seeks to that moment; plain lyrics fall back to text
- ✅ Queue, current index and position persisted to preferences and restored paused after process death (skipped if service queue is already active)
- 🟡 Gapless playback relies on ExoPlayer defaults
- ✅ Overlapping crossfade with a second ExoPlayer deck (Off/2/4/6/8 s, DSP processor clone, normalization-aware): the next track is preloaded 700 ms before the fade, fade progress is driven by the primary remaining time, the switch back to the primary happens at 90 % of the fade with a 260 ms handoff, and alignment adapts to a 15 ms tolerance
- ✅ Grid-aligned fade length: boundary chosen from downbeats (when downbeat confidence ≥ 0.15) or beats nearest to the base duration, fade clamped to 1.5–15 s
- ✅ Play/pause icon follows `playWhenReady`, so the button does not blink while a track is buffering
- ✅ Track-switch animation in Now Playing (cover scale/fade/slide in queue direction, title/artist slide) and mini-player title crossfade; artwork decode cache + preload removes placeholder flicker
- ⬜ Beat-phase alignment, harmonic/tempo matching (approximate: crossfade boundary snaps to the grid, mashup layers auto-varispeed)

## 3. Search and discovery
- ✅ Local fuzzy search with RU↔EN transliteration, layout switch, typo tolerance
- ✅ Search history (local, last 12 unique queries, chips in Search + clear)
- ✅ Endless «Моя волна»: when the queue has ≤ 2 tracks left, the next batch (15) is appended without interrupting playback (`appendToQueue`); a track is not repeated within 24 h (persisted 7-day play history in prefs), and once the whole library was played within a day repeats are taken oldest-first (least recently played, merging the wave and the regular play journal) and never the current track (`nextWaveBatch`, `WaveEndlessTest`)
- ✅ «Моя волна»: разнообразие и обратная связь. Honest accounting: a track enters the wave history only when it actually starts (`onWaveTrackStarted` on media-item transition), not when the batch is queued; the batch-qued set (`waveQueued`) prevents duplicates on extension. Diversity (`pickDiverse`): no more than 2 tracks by one artist in a row, no more than 20 % of the wave per artist and 34 % per album (caps are relaxed only when the library cannot fill the wave), neighbouring tracks come from different albums when the library has ≥ 2 albums, a soft penalty per repeated artist/album and a seeded tail jitter so the first picks are the best matches and the tail is varied; order stays deterministic for a seed. Signals (`WaveSignals`, `buildWaveSignals`): plays from the `play_events` journal (last 30 days) boost favourite artists (+0.06 per play, max +0.6), a track heard anywhere within 12 h is kept out of the fresh pool, a skip in the wave (position < 30 s and < 25 % of duration, `isWaveSkip`) removes the track for 7 days and its artist for 3 days (`wave_skips` in prefs, artist keys «artist:<name>», no seed/liked bonus for a skipped artist). `WaveSignalsTest`
- ✅ Local «Моя волна» with 8 mood presets: «Настроить» on the Home card opens picture cards (Сбалансированное, Спокойное, Светлое, Энергичное, Грустное, Ночное, Новое, Знакомое); «Применить» saves the mood, rebuilds the wave and starts playback immediately, «Сбросить» returns to neutral; the mood is persisted and shown under «Моя волна». Scoring weights tempo (BPM), energy (LUFS/loudness), valence (major/minor key) and novelty (liked/played). The «Радио» tile in Now Playing starts «Моя волна»
- ✅ «На каждый день» (плейлист дня): план на день (25 треков / до 100 мин) из корзин «знакомые» (лайки и игранные за 14 дней), «забытые» (60+ дней не трогали) и «библиотека»; вчерашнее не повторяется, «Обновить» уводит заменённые треки в конец, порядок — дуга энергии (тихо → пик на 60 % → тихо) с гармоническим порядком соседей по анализам BPM/Camelot/энерго-секциям; план хранится на день в prefs, экран «На каждый день» с карточкой на Главной
- ✅ Internet Archive online search + direct streaming playback, license link shown
- ✅ Jamendo search/streaming (user-supplied client_id)
- ✅ SoundCloud search/streaming (user-supplied registered client_id; no key scraping)
- ✅ Yandex Music search/streaming (user OAuth token; unofficial API; Plus needed for full tracks) — a token can be obtained via https://ym-token.marshal.dev/
- ✅ Yandex Music catalog: search by artists (`search?type=artist`) and albums (`search?type=album`), artist albums (`artists/{id}/direct-albums`), album tracks across volumes (`albums/{id}/with-tracks`); track lists can be downloaded with multi-select (checkbox mode) or a whole album with progress; dedupe skips already-in-library tracks and duplicates inside the batch (`YandexCatalogTest`)
- ✅ Dedicated «Яндекс Музыка» tab in Search (replaces the Internet Archive tab): with a token it loads «Мне нравится» first (`account/status` → `users/{uid}/likes/tracks` → `tracks?track-ids=…` in batches of 100, freshest first), 2+ typed characters switch the same tab to `/search?type=track` results; play resolves the stream via `download-info`, download saves to the library
- ⬜ Bandcamp и YouTube/YouTube Music (нет публичного API аудио и поиска; обходы anti-bot / InnerTube не поддерживаются)
- 🟡 Unified online search: local + «Яндекс Музыка» + online catalog tabs; the Internet Archive UI tab was replaced (client code kept, no tab); direct-stream downloads implemented
- ✅ Direct URL downloads with progress into app storage and automatic library import; downloads skip tracks already in the library (by title/artist/duration) and report «Уже в библиотеке»
- ✅ Unencrypted HLS download: master playlist variant selection, media segments and EXT-X-MAP concatenation; encrypted HLS rejected
- ✅ Shared 512 MB LRU stream cache for HTTP/HLS via Media3 `CacheDataSource`/`SimpleCache`, with size and clear action in Settings
- ⬜ Encrypted HLS, quality repacking
- ⬜ Alternate sources, radio by track/artist, new-release shelves

## 4. Audio quality and storage
- ✅ Real-time 10-band biquad DSP EQ (Media3 AudioProcessor), preamp, 6 presets, soft clamp, persisted state
- ✅ Output profiles (headphones/speaker/car/custom) with independent settings, persisted, automatic switching on audio device changes
- ✅ Loudness normalization: integrated LUFS (BS.1770 K-weighting + gating) when analysed, RMS fallback; Off / −14 dB / −11 dB, attenuation-only via player volume
- ✅ Integrated LUFS and approximate true-peak estimate in analysis (Room v9, shown in dialog)
- ✅ AutoEQ `ParametricEQ.txt` import (PK/LSC/HSC + Preamp) approximated into the 10-band DSP of the active profile; tests cover parsing and curve sampling
- ✅ Online AutoEq catalog search (recommended results from github.com/jaakkopasanen/AutoEq, cached locally) and on-demand ParametricEQ.txt download/apply; connected output device product name is auto-filled as the search query
- ✅ Peak limiter (−1 dBFS, instant attack + 120 ms release envelope) after EQ/preamp with per-profile toggle
- ✅ Headphone crossfeed (25% L/R blend) with per-profile toggle and persistence
- ✅ 3-band «Громче» maximizer (bass +4 dB, mid +0.8 dB, treble +3 dB) before the limiter, per-profile toggle
- ✅ EQ curve graph, reset profile, auto-preamp, copy to custom profile, loudness compensation by system volume
- ✅ 5-axis manual taste curve (bass/warmth/presence/high/air ±6 dB) mapped to 10 bands and persisted per profile
- ✅ Blind A/B taste calibration (up to 10 randomized comparisons with ±3 dB probes, live DSP preview, apply/cancel)
- ⬜ Koyama sequential line search / Gaussian-process Bayesian fitting
- ⬜ True-peak lookahead limiter
- ⬜ Offline bundled AutoEQ/RTINGS catalog
- ⬜ Opus/CAF-style storage policy, quality slider, repacking, storage budget
- ⬜ Cover repair/square covers/dominant-colour storage

## 5. Analysis and creative tools
- ✅ On-device full-track analysis (library menu → «Анализ трека»): whole file decoded up to 20 min (~11 kHz streaming resample, progress reported in the dialog); BPM (onset-flux autocorrelation), key/Camelot (chromagram + Krumhansl profiles), RMS/peak levels, integrated LUFS (BS.1770 gating), approximate 4× oversampled true peak, beat grid (period/phase + beat times list), downbeat phase/meter/confidence from low-band energy, and 15 s energy sections; stored in Room v10
- ✅ Automatic sequential analysis of new local tracks with Settings toggle/status; batch «Переанализировать все треки» with remaining/total progress; manual and automatic runs share a mutex
- ✅ Analysis drives the UI: BPM/key badges in track rows, «Темп» library sorting, beat-grid crossfade snapping, Chopped & Screwed grid requirement, «Моя волна» mood scoring
- ✅ Стили трека («Сделать версию…» в плеере): Nightcore, Sped up, Slowed + reverb, Daycore, Super slowed, Lo-fi, Vaporwave, 8D, Bass boosted, «Из другой комнаты», Chopped & Screwed — офлайн-рендер в WAV (files/renders) и добавление в библиотеку как «Название (стиль)»; вариспид, биквады, 8D-панорама (ITD + тень головы), реверб по комнатам, wow/flutter, хорус, бит-краш, сатурация, треск, мягкий лимитер; сила 0…100 %
- ✅ Chopped & Screwed по сетке долей: рубит последний такт каждой группы тактов, повторяет пару долей, дробит полу-доли (план реза + `ChopperEffect` с 240-кадровым рампом; `StyleChopTest`); диалог отключает стиль, пока нет свежей сетки долей
- ✅ «Минус» и «Акапелла» на стемах: гейны вокала и музыки по ползунку силы (1 − intensity), сумма четырёх стемов в WAV PCM16 44,1 кГц (`StemMix`, `StemStyleRenderer` + JVM-тесты)
- ✅ HTDemucs v4 на устройстве: ONNX Runtime (`onnxruntime-android`), куски 7,8 с с перекрытием 25 % (треугольное окно), sinc-ресемплер в 44,1 кГц, декод MediaCodec → сырой float32, WAV PCM16 стемы в LRU-кэше `<files>/stems/<key>/` с `manifest.json`; одно разделение за раз, отмена между кусками, проверка свободной памяти (1,2 ГБ) и места (320 МБ), лимит кэша 1,5 ГБ
- ✅ Модель HTDemucs v4 ONNX (158 МБ, MIT, StemSplit) не в APK: скачивается в Настройках → «Стемы» с прогрессом/отменой и проверкой SHA-256, там же размер кэша и его очистка; в диалоге стилей — кнопка «Разделить на стемы» с прогрессом. Проверено на устройстве 0.1.21: модель 165 612 636 Б, SHA-256 сошёлся; трек 68 с разделился за ~60 с, стиль «Минус» (сила 98 %) дал WAV, совпадающий с (drums + bass + other + 0,02·vocals)
- ✅ Миксап-редактор: «Смешать два трека» из плеера — интерактивный таймлайн по тактам (ручки длины, начала и конца клипа, −/+ такты), сдвиг тона ±3 полутона на слой (гранулярный питч-шифтер), 20-секундное превью (MediaPlayer), сохранение/замена/загрузка/удаление проектов (JSON в prefs); темп проекта по первому треку (сетка из анализа, округление до 0.5 BPM), авто-скорость ±16 % с октавой, старт по первой доле, гейны 0.90/0.85, фейды 20 мс / 2 с, мягкий лимитер; микс в WAV 48 кГц → библиотека «A × B (миксап)»; `MashupTimeline`, `MashupPlanner`, `MashupRenderer` + JVM-тесты
- ✅ Live cover animations («Живая обложка»): Выключено / Дыхание / Ореол / Пульс / Рябь / Спектр / Волна / Аура / Винил / Авто, ползунок силы, настройки сохраняются; обложка реагирует на звук через `LiveCoverAudioProcessor` (bass/low/mid/high meter из DSP-цепочки)
- ✅ Track-switch и play/pause polish (см. раздел 2)
- ⬜ Разделение стемов для потоковых/онлайн-треков (пока только локальные файлы) и UI-микшер стемов / воспроизведение отдельных стемов
- ⬜ Стемовые пресеты («Минус»/«Акапелла» на клипах) в редакторе миксапов
- ⬜ Экспорт/импорт проекта миксапа файлом, обрезка клипов с точностью меньше такта, live-превью во время воспроизведения
- ⬜ Word-level karaoke, ручной сдвиг тайминга лирики, пользовательские файлы текстов
- ⬜ Отдельные профили/палитры live-обложек на трек

## 6. Podcasts, recognition, sharing
- ✅ Podcast flag per track (manual toggle, backup), «Подкасты» library shelf with progress bars, resume position, ±seek (−15 s / +30 s) and playback speed cycling in Now Playing
- ✅ Configurable auto-classification by duration (Выкл/15/20/30/45/60 мин) applied on import/download and via «Применить правило к библиотеке»
- ⬜ Swipe mark-played actions
- ⬜ Microphone recognition (replace ShazamKit with a licensed service)
- ✅ Share local/downloaded track via Android sharesheet (FileProvider) and export original file via SAF (no re-encoding)
- ✅ Track share card: 1080×1080 JPEG with artwork, title, artist, album and BPM/key badges shared as image
- ✅ Collection share card with library stats and top artists
- ✅ Sleep timer (Off/15/30/45/60/90 min) with countdown and pause on expiry
- ⬜ M4A/AAC transcode export

## 7. Platform integrations
- ✅ Android notification + MediaSession (custom `PureMusicNotificationProvider`, channel `puremusic_playback`)
- ✅ Update check on launch: GitHub latest release (anon API), at most once per 24 h; dialog with «Скачать» only when a newer version exists (`UpdateCheck`, `UpdateChecker`). In-app update download: APK is saved to `files/updates` with progress and cancel, then opened with the system package installer via FileProvider + `REQUEST_INSTALL_PACKAGES` (no external browser); when install permission is missing the dialog offers «Разрешить установку» and continues automatically after returning from settings. Manual check button in Settings → «О приложении» → «Проверить обновления»
- ✅ Now Playing is an in-window full-screen layer (not a separate dialog window): edge-to-edge with the scene gradient behind the status bar on every Android version, sits above the bottom navigation, BackHandler closes it; swipe down (pull the screen down when the list is at the top) moves content with rubber-band resistance, fades it slightly, springs back below 92 dp and animates off-screen (210 ms) before dismissing; swipe up on the lifted mini-player (lift follows the finger, ≥ 48 dp) reopens Now Playing which slides/fades in (260 ms); swipe left/right on the cover or on the mini-player switches track (next/previous) with drag feedback and spring-back; the layout uses the same design tokens on every screen size (scrollable, no compact shrinking). Dialog card heights are capped to 90 % of screen height (style, mashup, wave mood)
- ✅ 120 Hz-ready rendering: display's highest refresh rate requested via `preferredRefreshRate` (Android 11+) / highest-frequency display mode (older); custom animations advanced by `withFrameNanos` with state read only in draw/layer phase (no per-frame recomposition), glass backdrop re-recorded ≤ 60 Hz while UI draws at full rate, home card animation paused when covered by full-screen dialogs. Measured on vivo X200 Pro (mode 1440×3168@120): 8.3 ms vsync, Home animation ~117–121 fps with 1–2 % janky frames, Now Playing live cover ~120 fps, scrolling 120 Hz with ~7 % janky frames (mostly touch-input latency).
- ✅ vivo OriginOS Origin Island support: built as `com.salt.music` (whitelisted package) — status-bar capsule, expanded island and Origin Player card driven by the standard MediaSession; Settings.Secure `MusicWidgetMix_MusicSource` switched to the app on this device
- ✅ Monochrome launcher icon layer (Android 13+)
- ⬜ Quick Settings tile / widget for recognition
- ⬜ Android Auto / automotive browse tree
- 🟡 Import/export to user folders: original file export and share are done; folder-level import/export and batch export are not
