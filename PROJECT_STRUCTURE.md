# Ethereal Project Structure

## Gradle Modules
- `:app` — Android application entry point, playback service, downloads, widgets, lock screen player, and navigation shell (`applicationId = "com.music.etherealv2"`).
- `:core` — Kotlin Multiplatform core models, InnerTube/addon/source clients, lyrics providers, Listen Together sync, Automix DSP/analysis, and Discord gateway client.
- `:ui` — Shared Compose UI screens, player layouts (Default, Vinyl, Poster), expressive lyrics, and reusable frosted/glass components.
- `native/` — C/C++ audio DSP and native bridges.
- `web-links/` — Vercel-hosted universal App Links landing page (`ethereal://` deep links & party invites).

## App Package Layout (`app/src/main/java/com/music/etherealv2/`)
- `auth/` — YouTube, Spotify, and Discord authentication flows.
- `data/` — Repositories, settings (`AppSettings`), update & changelog checker (`AppUpdateChecker`), Discord RPC, Listen Together, scrobbling, backups, and media sources.
- `download/` — Concurrent download queue, DASH/HLS offline fetchers, and media tagging.
- `playback/` — `PlaybackService`, `AudioCache`, `CrossfadeController`, smart buffering, bit-perfect USB DAC output, Bluetooth codec tracking, and karaoke stems.
- `ui/navigation/` — `AppNavigator`, `AppDestination`, and `ShellTransitions` (`pageTransitionSpec`, `RetainedTab`).
- `ui/screens/` & `ui/screens/settings/` — App-level screens, `SettingsSheet`, `ChangelogBottomSheet`, and integrations.
- `ui/components/` — Frosted top bar, progressive edge blurs (`TopFadeBlur`, `BottomFadeBlur`), account switcher, update dialogs, and backdrop/glass effects.
- `ui/player/` — Android player host, canvas video player, share cards/videos, and sheet motion.
- `ui/lockscreen/` — Lock screen full-bleed player.
- `ui/replay/` — Year-in-review story & stats.
- `widget/` — Home screen media widgets.
