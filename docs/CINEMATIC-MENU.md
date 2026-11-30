# Cinematic bus-stop main menu

The `CinematicMenu` module (Client category, enabled by default) replaces the vanilla title screen with a full-screen Saturn-branded scene. It is a normal rebindable/savable module: disable it or set `Background` to `Vanilla` to restore vanilla exactly, and set `Background` to `Orbit` to use the original Saturn orbit backdrop without the frame pack.

## Assets

Assets are external to the jar. Put them in the active game directory; if that directory has no frame pack, the client also checks the standard `%APPDATA%\.minecraft` profile and a local `run/` development profile before falling back to the procedural placeholder:

```text
<gameDir>/Saturn Client/cinematic/bus_stop/
├── menu.mp3                   optional soundtrack; plays only when Music is On
├── frames/
│   └── frame_000000.jpg       composited 60-second loop, 60 fps (PNG also works)
└── bus_frames/
    └── frame_000000.png       optional bus pass for non-baked packs, RGBA with transparency
```

Music is never auto-detected or auto-played, even if an old `Anime Thighs.mp3` or `Pillow.mp3` remains in the pack. To add a soundtrack later, name it exactly `menu.mp3` (or `menu_music.mp3`) and turn on the `Music` setting.

An original software-rendered loop is written to the default profile at `%APPDATA%\.minecraft\Saturn Client\cinematic\bus_stop`: 180 ambient frames (3 s) and 540 bus-stop frames (9 s), 1920×1080 at 60 fps. It is produced by `tools/render_bus_stop.py`, a pure Python/Numpy/Pillow 2.5D renderer with a wet road, bus shelter, a bus that decelerates and stops, doors opening, passengers walking away, subtle rain, warm lamps, and JJK-influenced indigo/pink accents. It is not ripped from the YouTube reference and is not a Blender render; it exists for machines where Blender is unavailable:

```powershell
python tools/render_bus_stop.py `
  --output "$env:APPDATA\.minecraft\Saturn Client\cinematic\bus_stop" `
  --width 1920 --height 1080 --fps 60 --ambient-frames 180 --bus-frames 540 --rain-drops 170
```

If a real Blender/MP4 master becomes available, export it with `tools/export-cinematic.ps1` instead. The runtime only recognises an explicitly named `menu.mp3`; the export script can still be used for frame extraction and optional bus segments:

```powershell
powershell -ExecutionPolicy Bypass -File tools/export-cinematic.ps1 `
  -Video "C:\renders\bus_stop.mp4" `
  -GameDir "$env:APPDATA\.minecraft" `
  -Pack bus_stop `
  -Fps 60 -Width 1920 -Height 1080 `
  -BusClip -BusStart 12 -BusEnd 17
```

Frame filenames are sorted lexicographically, so zero-padded names are required. `bus_frames` is optional; without it the random bus pass is skipped. Music is opt-in via `Music` and only reads `menu.mp3` or `menu_music.mp3`; with music off the menu plays only the restrained thunder and bus soundscape — rain is visible in the frames but has no synthesized audio. The `Frame pack` setting also accepts `Cinematic`, which reads the same layout from `cinematic/cinematic/...`.

If a composited MP4 preview is available, its frames can replace `frames/` directly. Add a `preview.txt` marker in the pack folder to tell the client that the bus is already baked into those frames: the separate `bus_frames` overlay is then skipped, while engine/door/footstep audio stays synced to the clip's own loop position. The installed default pack is a 60-second loop (3600 frames at 60 fps) built from the full 9-second `bus_preview2.mp4`; the 9-second version and the original layered pack are kept as backups in `frames_9s_baked/` and `frames_procedural_ambient/`. To reproduce a baked pack, run `tools/export-cinematic.ps1` with `-BakedPreview` and `-LoopSeconds 60`.

The client never decodes MP4 at runtime; the MP4/WebM remains the editing master and the mod streams image frames in pure Java. Frames may be PNG or JPEG; JPEGs are decoded by the JDK image reader because Minecraft's `NativeImage.read` only accepts PNG. Images are scaled to at most 960×540 before upload, and playback advances from the render loop rather than the 20 TPS game tick, so a 60 fps sequence can actually display 60 distinct frames per second. A small daemon worker pool decodes the next frames ahead of playback, so the render thread only copies finished pixels into the texture and uploads them. The optional MP3 soundtrack is decoded by the bundled pure-Java JLayer library. No JNI/native video decoder is used.

## Reference direction

The intended scene is an original blend of the supplied references:

- A cozy rainy bus stop at night with a visible road, shelter, and a bus passing in the distance, inspired by `https://www.youtube.com/watch?v=pRtvZ6lLS5I`. The linked clip is third-party stock footage; it is a mood reference only and is not copied into the mod.
- Cool blue-grey night air, wet asphalt reflections, warm amber street lamps, and restrained rain.
- Jujutsu Kaisen palette influence: muted indigo/navy shadows, pale pink/white highlights, and the fixed Saturn gold accent `0xFFD7A94A`. No teal/cyan paste.

## Controls and visuals

- Hovering an earphone icon reveals a volume slider. Clicking it changes `Music volume`; the slider position is configurable with `Earphone X`/`Earphone Y` if it overlaps your scene.
- Rain streaks and thunder flashes are procedural in the frame pack. `Rain volume` controls only the drawn streaks; rain audio is disabled, while thunder follows `Thunder volume` and `Thunder interval`.
- The bus clip approaches, idles while the doors open and passengers walk away, then pulls out. Its synthesized engine, brake hiss, door note, and soft footsteps follow `Engine volume` and the exact clip position; no audio file is required.
- The custom GUI uses the existing Saturn orbit glass/SDF shader stack. `Glass opacity`, `Blur radius`, `Grain`, `Hover glow`, and `Hover bloom` are live module settings.
- The title screen applies a cool full-screen indigo/navy gradient over the frame pack with a restrained pale-pink lower-right highlight; the bus-stop loop and Saturn sky remain visible.
- A generated transparent Saturn sprite floats in the upper-right sky. The ring colour is fixed to `0xFFD7A94A`; the 60-second frame pack is untouched. Toggle it with `Sky Saturn`.
- Remaining custom menu labels use the bundled Hitmarker display font; toggles are drawn from the existing Hitmarker TTF in `assets/saturnclient/fc27/fonts/` by `tools/build_menu_font.py`.
- Accessibility/language icon buttons and the `Mods` button are passed through unchanged: their labels are no longer stretched across their small hitboxes, and Essential's button keeps its own font and highlight.
- Vanilla title buttons keep their real positions, hitboxes, and actions; only their rendering is replaced.
- The server list screen draws the same background behind vanilla text and widgets; no server-list text or widget behaviour is changed. Toggle it with `Server list background`.
- Essential compatibility: the real `TitleScreen` instance, its widget list, `init`, `super.extractRenderState`, and normal mouse/keyboard dispatch are preserved. Only vanilla `net.minecraft.*` widget drawing is visually suppressed and redrawn; Essential's own menu proxies and Elementa overlays continue to render and receive input. No Essential classes are compiled against or required.

Weather defaults are intentionally restrained: `Rain volume` 18% (visual only), `Thunder volume` 12%, and `Thunder interval` 42s. Thunder is a soft rumble without a sharp crack; the rain stays visible but is silent.

## Module settings

`Background` (Cinematic/Orbit/Vanilla), `Frame pack` (Bus Stop/Cinematic), `Target FPS`, `Bus events`, `Bus interval min`/`max`, `Engine volume`, `Glass opacity`, `Blur radius`, `Grain`, `Hover glow`, `Hover bloom`, `Audio`, `Music` (Off by default), `Loop music`, `Music volume`, `Rain volume` (visual only), `Thunder volume`, `Thunder interval`, `Sky Saturn`, `Server list background`, `Earphone slider`, `Earphone X`, `Earphone Y`, `Reload frames`.

## Third-party audio decoder

JLayer (`javazoom:jlayer:1.0.1`, LGPL 2.1) is bundled through Gradle/JarJar for MP3 playback. It is used only as a decoder; volume scaling is applied in Saturn Client code before samples reach the audio line.
