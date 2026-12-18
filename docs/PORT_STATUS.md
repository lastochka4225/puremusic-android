# Port status vs. iOS PureMusic

Legend: ✅ implemented and build-verified · 🟡 partial · ⬜ planned

## 1. Library and files
- ✅ SAF import of local audio + persistable URI permission
- ✅ Open audio from other apps (`ACTION_VIEW`, singleTop + onNewIntent)
- ✅ Room library, migrations v1→v2→v3→v4→v5→v6→v7→v8→v9, exported schema
- ✅ Title/artist/album/duration/size metadata, filename parsing
- ✅ Embedded cover extraction and cached downsample display
- ✅ Auto cover loading from Deezer/iTunes with strict matching, background worker and manual batch fetch
- ✅ Favorites, filtering, sorting, metadata editing, library deletion
- ✅ Album and artist grouping with detail screens (case-insensitive grouping, play all, queue/like/playlist actions)
- ✅ Adaptive launcher icon (vinyl + music note)
- ✅ Playlists create/add/remove/delete/play
- ✅ JSON metadata/favorites/playlists backup export+import
- ⬜ Library snapshots and full music-folder backup

## 2. Playback and queue
- ✅ Media3 ExoPlayer + MediaSessionService, notification/lockscreen controls
- ✅ Queue with start index, play next, add to queue, remove item, save queue as playlist, shuffle, repeat all/one
- ✅ Full Now Playing screen with seek, queue, mini-player
- ✅ Playback progress persistence (Room v6) + resume-on-play, Home «Продолжить» section with progress bars
- ✅ Play counts and local listening journal (play_events, 90-day retention); Settings shows 7-day stats, daily activity and top artists/tracks
- ✅ LRCLIB lyrics dialog (plain or synced text, retry, loading/error states)
- ✅ Queue, current index and position persisted to preferences and restored paused after process death (skipped if service queue is already active)
- 🟡 Gapless playback relies on ExoPlayer defaults
- ✅ Overlapping crossfade with a second ExoPlayer deck (Off/2/4/6/8 s, beat-grid aligned, DSP processor clone, normalization-aware); swaps to the primary deck at ~90% of the fade
- ⬜ Beat-phase alignment, harmonic/tempo matching

## 3. Search and discovery
- ✅ Local fuzzy search with RU↔EN transliteration, layout switch, typo tolerance
- ✅ Search history (local, last 12 unique queries, chips in Search + clear)
- ✅ Local «Моя волна»
- ✅ «На каждый день» (плейлист дня): план на день (25 треков / до 100 мин) из корзин «знакомые» (лайки и игранные за 14 дней), «забытые» (60+ дней не трогали) и «библиотека»; вчерашнее не повторяется, «Обновить» уводит заменённые треки в конец, порядок — дуга энергии (тихо → пик на 60 % → тихо) с гармоническим порядком соседей по анализам BPM/Camelot/энерго-секциям; план хранится на день в prefs, экран «На каждый день» с карточкой на Главной
- ✅ Internet Archive online search + direct streaming playback, license link shown
- ✅ Jamendo search/streaming (user-supplied client_id)
- ✅ SoundCloud search/streaming (user-supplied registered client_id; no key scraping)
- ✅ Yandex Music search/streaming (user OAuth token; unofficial API; Plus needed for full tracks)
- ✅ Dedicated «Яндекс Музыка» tab in Search (replaces the Internet Archive tab): with a token it loads «Мне нравится» first (`account/status` → `users/{uid}/likes/tracks` → `tracks?track-ids=…` in batches of 100, freshest first), 2+ typed characters switch the same tab to `/search?type=track` results; play resolves the stream via `download-info`, download saves to the library
- ⬜ Bandcamp and YouTube/YouTube Music (no public audio/search API; anti-bot / unofficial InnerTube not ported)
- 🟡 Unified online search: local + «Яндекс Музыка» + online catalog tabs; the Internet Archive UI tab was replaced (client code kept, no tab); direct-stream downloads implemented
- ✅ Direct URL downloads with progress into app storage and automatic library import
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
- ⬜ Offline bundled catalog and taste calibration
- ⬜ Opus/CAF-style storage policy, quality slider, repacking, storage budget
- ⬜ Cover repair/square covers/dominant-colour storage

## 5. Analysis and creative tools
- 🟡 BPM (onset-flux autocorrelation), key/Camelot (chromagram + Krumhansl profiles), RMS/peak levels, beat grid (period/phase) and 15-second energy sections implemented and tested on synthetic signals; BPM/key badges, tempo sorting and Camelot/tempo-aware My Wave are wired; automatic sequential analysis of new local tracks with Settings toggle/status; batch «Переанализировать все треки» with progress
- ✅ Стили трека («Сделать версию…» в плеере): Nightcore, Sped up, Slowed + reverb, Daycore, Super slowed, Lo-fi, Vaporwave, 8D, Bass boosted, «Из другой комнаты» — офлайн-рендер в WAV (files/renders) и добавление в библиотеку как «Название (стиль)»; вариспид, биквады, 8D-панорама (ITD + тень головы), реверб по комнатам, wow/flutter, хорус, бит-краш, сатурация, треск, мягкий лимитер; сила 0…100 %
- ✅ Миксап (первый срез): «Смешать два трека» из плеера — слои параллельно, темп проекта по первому треку (округление до 0.5 BPM), авто-скорость ±16 % с октавой, старт по beatOffset из анализа, гейны и фейды, микс в WAV 48 кГц → библиотека «A × B (миксап)»; `MashupTimeline` (autoRate, overlap, layout CHAIN/LAYER, lengthBeats), `MashupPlanner`, `MashupRenderer` + JVM-тесты
- ⬜ Полный редактор миксапов: интерактивный таймлайн/обрезка клипов, сдвиг тона (авто ±3 полутона), live-превью, сохранение проектов, экспорт проекта, стили на стемах («Минус», «Акапелла» — нужны стемы) и Chopped & Screwed (нужна рубка по тактам)
- ⬜ HTDemucs stem separation (CoreML → ONNX/TFLite conversion required)
- ⬜ Live cover animations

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
- ✅ Android notification + MediaSession
- ⬜ Quick Settings tile / widget for recognition
- ⬜ Android Auto / automotive browse tree
- ⬜ Import/export of audio files to user folders
