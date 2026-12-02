# CustomDiscs — custom music discs for Paper 26.2

Drop `.mp3` / `.ogg` files into a folder, run `/disc reload`, get the disc with `/disc get "Song Name"`,
put it in a jukebox. A resource pack with sounds, item models and textures is generated automatically.

* Target: **Minecraft Java 26.2, Paper 26.2** (Paper API `io.papermc.paper:paper-api:26.2.build.+`), **Java 25**.
* Resource-pack format written: `min_format/max_format = [88, 0]` (26.2).
* Requires **FFmpeg** (with the libvorbis encoder) on the server machine for MP3 conversion.

## Build

Requires JDK 25 and Gradle 9.1+ (no wrapper is included because it could not be generated offline):

```
gradle build          # runs unit tests, produces build/libs/CustomDiscs.jar
```
or push to GitHub: `.github/workflows/build.yml` builds it with Java 25 and uploads the JAR.

## Install

1. Install FFmpeg (`apt install ffmpeg`, `brew install ffmpeg`, `winget install ffmpeg`) so `ffmpeg` is on the PATH
   (or set `audio.ffmpeg-path` in `config.yml`).
2. Put `CustomDiscs.jar` into the server's `plugins/` folder and start the server.
3. Put MP3/OGG files into `plugins/CustomDiscs/music/` (e.g. `ocean drive.mp3` -> disc "Ocean Drive", id `ocean_drive`).
4. Optional textures: `plugins/CustomDiscs/textures/random/*.png` and `textures/specific/<disc id>.png`.
5. Run `/disc reload` (or restart). Conversion happens on a background thread; you get a message when finished.
6. `/disc get "Ocean Drive"`, right-click a jukebox with it.
7. **Host the resource pack** (below), otherwise players hear nothing and see a missing-model icon.

## Resource pack: generating vs hosting vs delivering

* **Generated** automatically to `plugins/CustomDiscs/resourcepack/CustomDiscs-ResourcePack.zip` (+ `.sha1`).
  It only uses the `customdiscs` namespace; vanilla assets are not modified. The ZIP is reproducible: its SHA-1
  only changes when songs/textures change.
* **Hosting** is YOUR job: upload the ZIP to any host with a direct HTTPS link.
* **Delivering** to players: either set `resource-pack=<url>` and `resource-pack-sha1=<hash from /disc pack>` in
  `server.properties`, **or** enable `resource-pack.delivery` in this plugin's `config.yml` (URL; the hash is taken from the
  generated pack). Use only one of the two. Re-upload after every change.

## Textures

PNG, square, 16x16 (32x32 also fine), transparent background, lowercase names.
`textures/specific/<id>.png` always wins; otherwise one PNG from `textures/random/` is chosen uniformly at random
(repeats allowed, no anti-repeat) and remembered in `discs.yml`. No textures -> vanilla disc look.

## Commands and permissions

| Command | Permission (default) |
|---|---|
| `/disc help`, `get <name>`, `list [page]`, `info <name>`, `top`, `stats`, `pack`, `stop [all]` | `customdiscs.use` (everyone) |
| `/disc get <name> <player>` | `customdiscs.give` (op) |
| `/disc reload`, `/disc pack send [player]` | `customdiscs.admin` (op; includes the other two) |

Names with spaces use quotes: `/disc get "Ocean Drive"`. Tab completion is supported. `commands.public-get: false`
makes `/disc get` require `customdiscs.give`.

## Files

Editable: `config.yml`, `music/`, `textures/`. Managed by the plugin (don't edit): `discs.yml`, `statistics.yml`,
`cache/`, `resourcepack/`. Removing a music file makes the disc unobtainable but keeps its statistics.

## How it works / design decisions

* **Items**: a vanilla disc item (`items.base-material`) with its `jukebox_playable` component removed, a persistent
  data tag `customdiscs:disc_id`, and an `item_model` component `customdiscs:<id>`. Vanilla discs are never touched.
* **Jukebox**: Paper cannot register new vanilla jukebox songs at runtime, so the plugin handles insertion itself:
  right-clicking a jukebox with a custom disc stores the disc in the real jukebox and plays the sound
  `customdiscs:<id>` at the jukebox (category RECORDS, configurable volume/pitch). Right-click ejects it (vanilla);
  a 10-tick validator notices removal (click, hopper, break, explosion) and stops the song. Songs end on their own.
* **Mono audio**: Minecraft only fades mono sounds with distance, so audio is converted to mono by default.

## Known limitations

* Hoppers cannot *insert* custom discs (vanilla refuses non-playable items); they can extract them, which stops the song.
  Redstone does not start jukeboxes in vanilla; comparators read 0 for custom discs.
* Stopping a sound is per player, not per location: if two jukeboxes in one world play the same song, stopping one also
  cuts it for players hearing both. Different songs are fully independent.
* Playback does not resume after a restart or chunk unload; re-insert the disc.
* Players who walk into range after a song started do not hear it (vanilla jukeboxes can sync late joiners; this can't).
* Ogg Opus/FLAC-in-ogg without FFmpeg are rejected (Minecraft needs Vorbis).

## Verification status (be honest)

| Item | Status |
|---|---|
| Paper 26.2 needs Java 25; pack format 88.0; API coordinates | Checked against web sources, not the official docs site directly |
| Bukkit/Paper-dependent code (commands, jukebox, items, config, stats, delivery) | Implemented. **NOT compiled** (no JDK 25/network in the authoring sandbox) |
| Gradle build | Written, **never run** |
| Bukkit-free core (ids, tokenizer, FFmpeg conversion, Ogg duration, textures, pack ZIP, scan/sync lifecycle) | **Compiled (Java 21) and 19 unit tests passed** with real FFmpeg; pack JSON validated with Python, OGG verified with ffprobe |
| Quoted-argument parsing | Unit-tested (tokenizer only; the command class itself not run) |
| Anything on a real Paper 26.2 server | **Not tested** |

### Please check first on a live server (highest risk)

1. `gradle build` compiles. Likely fix spots if not: `DataComponentTypes.JUKEBOX_PLAYABLE/ITEM_MODEL`, `ItemStack#unsetData/setData`.
2. Inserting a disc: it should sit in the jukebox and your song should play. `Jukebox#setRecord` + `update()` may emit the
   vanilla sound of the base disc; `jukebox.suppress-vanilla-sound` tries to cancel it. If you hear a stray "13", tell me.
3. Right-click ejects the disc and the music stops within half a second.
4. Resource pack loads (sound plays, texture shows) once hosted.
