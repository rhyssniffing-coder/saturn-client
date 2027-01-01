# Saturn Client architecture (Minecraft 26.4.1, Fabric, Java 25)

> Version-locked analysis. Everything below describes **this checkout only**. Nothing here assumes a future update, a newer loader, or a different Minecraft version. The codebase is pure Java — there is no JNI/native layer.

This document is the framework-level companion to [`MODULES.md`](MODULES.md) (per-module behaviour) and [`MODULE-IDEAS.md`](MODULE-IDEAS.md) (how to recombine mechanisms into new modules).

---

## 1. Build and entry point

| Property | Value |
| --- | --- |
| Minecraft | `26.4.1` (`gradle.properties`) |
| Fabric Loader | `0.20.1` |
| Fabric API | `0.170.1+26.4.1` |
| Loom | `1.19.7` |
| Java | release/source/target `25` |
| Mixin config | `saturnclient.client.mixins.json`, `required: true`, package `dev.saturnclient.mixin`, `defaultRequire: 1` |
| Entrypoint | `dev.saturnclient.Saturn Client` (`ClientModInitializer`, `environment: client`) |

`fabric.mod.json` declares the mod as client-only and depends on `fabricloader >= 0.20.0`, `minecraft ~26.4.1`, `java >= 25`, `fabric-api *`.

**Static init order** (`Saturn Client`, declaration order):

1. `MOD_ID = "saturnclient"`
2. `EVENTS = new EventBus()`
3. `MODULES = new ModuleManager()`
4. `CONFIGS = new ConfigManager(MODULES, gameDir)`
5. `FRIENDS = new Friends(gameDir)`
6. `ROTATIONS = new RotationManager()`
7. `TARGETS = new CombatTargets()`

`SaturnClient.id(path)` builds `Identifier.fromNamespaceAndPath("saturnclient", path)`.

**`onInitializeClient()`** performs, in order:

1. `MODULES.init()` — constructs and registers all modules, subscribes the manager to the bus.
2. `CONFIGS.init()` — creates `<gameDir>/Saturn Client/configs`.
3. `FRIENDS.init()` — loads `friends.json`.
4. Registers lifecycle callbacks: `CLIENT_STARTED → CONFIGS.loadAutosave()`, `DISCONNECT → CONFIGS.autosave()`, `CLIENT_STOPPING → CONFIGS.autosave()`.
5. Registers `START_CLIENT_TICK → this::startTick`, `END_CLIENT_TICK → this::endTick`.

**There are no global keybinds in `SaturnClient.java`.** All binds are per-module (`Module.bind()` / `bindMode()`), polled by `ModuleManager.handleBinds()` from `PreTickEvent`.

---

## 2. Exact per-tick order

```
START_CLIENT_TICK
  CriticalHitTiming.resetSprint()
  ROTATIONS.beginInputTick()
  MODULES.beforeTick()  →  PreTickEvent
      priority 140: ModuleManager.onSlotReset  → SlotSelection.resetForInventory
      priority 110: VelocityModule.beforeTick
      priority 120: NoSlowModule.beforeTick
      priority  10: FreelookModule.onPreTick
      priority  20/30/...: Backtrack, KnockbackDelay, attack-related handlers
      priority  60: AutoTotemModule?  (packet-driven handlers vary)
      priority 170-230: swap planners and bind handling (e.g. 230 = handleBinds)
  ── vanilla tick + input/packet mixins ──
      KeyboardInputRotationMixin.tick TAIL:
          InputEvent → SilentMoveFix.correct → TargetStrafe.remap → AutoTotem hold
      MinecraftCombatInputMixin.handleKeybinds:
          ManualUseEvent, TargetRefreshEvent, MODULES.tickInput(client)
      ConnectionMixin.send: PacketSentEvent, AttackEvent, PostAttackEvent
      ClientPacketListenerCombatLagMixin: IncomingPacketEvent
      ConnectionRotationMixin.send RETURN: TickBoundaryEvent, rotation bookkeeping
END_CLIENT_TICK
  ROTATIONS.beginTick()
  MODULES.tick(client)              → enabled modules in registration order
  ROTATIONS.apply(client)
  MODULES.afterTick(client)         → RotationsModule.capture + ClickGuiModule.tickAnimations
```

Lower `@EventHandler` priority numbers run first. `EventBus` sorts by `(priority, registration sequence)` ascending.

---

## 3. Module contract

`dev.saturnclient.systems.modules.Module` (abstract):

- **Immutable identity:** `name`, `description`, `category` (fixed at construction; default `Category.RENDER` if omitted). Duplicate names are rejected case-insensitively at registration. Every registered module now has a real, module-specific description; `FcScreen` renders `description()` verbatim in the detail panel.
- **Settings:** `List<Setting<?>> settings`, immutable `settingsSnapshot`. `addSetting(T)` appends and rebuilds the snapshot; any setting named `"Raycast"` is forced to the end of the user settings. `bindMode` (`TOGGLE`/`HOLD`) and `bind` (`-1` = None) are appended automatically.
- **State:** `boolean enabled`; all modules start **disabled** — enabled state comes from autosave/config on `CLIENT_STARTED`.
- **Lifecycle:** `setEnabled(boolean)` is a no-op when unchanged. Enabling: set flag → `onEnable()` → subscribe to `EVENTS` unless `alwaysListening()`. Disabling: unsubscribe → `onDisable()`. Toggle announcement via `notifyToggle` unless `announcesToggle()` is false.
- **Hooks:** `onEnable()`, `onDisable()`, `tick(Minecraft)` and `tickInput(Minecraft)` (only called while enabled and `client.player != null`), `alwaysListening()`, `announcesToggle()`, `delayRemaining()`, `delayLimit()`.
- **Event handlers:** private/protected non-static `void` methods with exactly one parameter, annotated `@EventHandler(priority = n)`. `EventBus.scan()` walks the class hierarchy and uses `MethodHandles` + `LambdaMetafactory`, so private handlers work.
- **`alwaysListening()` modules** are subscribed at `register()` and never unsubscribed; their handlers must self-gate on `isEnabled()`.

`ModuleManager`:

- `init()` is idempotent. It pre-constructs several instances for cross-module access (`velocity`, `esp`, `criticals`, `shieldBreaker`, `spearSwap`, `autoMace`, `autoCrystal`, `autoDrain`, `autoWeb`, `spinbot`, `omnisprint`, `rotationVisuals`, `clickGui`, `targetHud`, `watermark`) before calling `register(new XModule())` for all **92** modules.
- Registration order is canonical for GUI listing and `tick()` order. `get(Class<T>)` throws `IllegalArgumentException` for unregistered classes; there is no name lookup.
- `handleBinds`: `HOLD` enables on press edge and disables on release/unfocus; `TOGGLE` toggles on press edge. Binds are suppressed while typing, in chat/sign/book screens, or while the menu is capturing a bind.
- `canUseBind`: window must be focused; blocks when `FcScreen.isTyping()`, `ChatScreen`, sign/book screens or a focused `EditBox`.

`Category`: `RENDER` (Visuals), `COMBAT`, `PLAYER`, `CLIENT`, `MOVEMENT`, `HUD`, `CONFIG`, each with title and `assets/saturnclient/icons/clickgui/<slug>.png`.

---

## 4. Event bus

One shared `EventBus` (`SaturnClient.EVENTS`). `post(E)` dispatches on the **exact runtime class** — no supertype/interface matching. If the event is a `CancellableEvent`, dispatch stops after a handler cancels it. Handlers are validated at subscription time; invalid signatures throw `IllegalStateException`.

| Event | Shape | Producer |
| --- | --- | --- |
| `PreTickEvent` | `(Minecraft client)` | `ModuleManager.beforeTick` (from `startTick`) |
| `PostAttackEvent` | `(Minecraft client)` | `ConnectionMixin` (attack packet, RETURN) |
| `AttackEvent` | `(Minecraft client, int entityId)` | `ConnectionMixin` |
| `PacketSentEvent` | `(Minecraft client, Packet<?> packet)` | `ConnectionMixin` |
| `IncomingPacketEvent` *(cancellable)* | `(ClientPacketListener source, Packet<?> packet)` | `ClientPacketListenerCombatLagMixin` (bundle-aware) |
| `ManualUseEvent` *(cancellable)* | `(Minecraft client)` | `MinecraftCombatInputMixin` |
| `TargetRefreshEvent` | `(Minecraft client)` | `MinecraftCombatInputMixin` |
| `InputEvent` | `(Minecraft client, Input input)` — `input(...)` is mutable | `KeyboardInputRotationMixin` |
| `InteractionEvent` | `(Minecraft client)` | `MultiPlayerGameModeSpinbotMixin` (all attack/use/drop/break methods) |
| `OverlayRenderEvent` | `(Minecraft client, GuiGraphicsExtractor graphics)` | `GuiModuleListMixin` |
| `TickBoundaryEvent` | `()` | `ConnectionRotationMixin` |
| `ModuleToggleEvent` | `(Module module, boolean enabled)` | `ModuleManager.notifyToggle` |

Notable priorities (ascending = earlier): bind handling `230`, slot reset `140`, swap planners `110–220`, `PostProcessing` guards, Killaura/Aimbot rotations priority `1`, Spinbot `-1`, Omnisprint `-2`, GrimSpeed `-3`, AutoExp `-100`, Freecam input `1000`, `AutoTotem` input `Integer.MAX_VALUE`.

---

## 5. Settings and config

### Setting types

| Type | Backing | Behaviour / display |
| --- | --- | --- |
| `BooleanSetting` | `Boolean` | `setValue(boolean)`, On/Off |
| `IntSetting` | `Integer` + min/max | `setValue` clamps, `cycle()` wraps, `bounded()` allows larger restored values, `restore(int)` |
| `StepSetting` | `int[] steps` | snaps to nearest step, index-based fraction |
| `PercentSetting`, `SecondsSetting`, `MillisecondsSetting`, `HeartsSetting` | `IntSetting` subclasses | tenths of a second, half-hearts, etc. |
| `ColorSetting` | ARGB `Integer` + HSV | `select(h,s,b)`, `#RRGGBB` |
| `ModeSetting` | `String` + choices | `onChanged(...)`, `selectChoice(...)`, wraps |
| `RaycastSetting` | `ModeSetting` (`Normal`/`Target`) | `target()`; auto-sorted last |
| `BindModeSetting` | `TOGGLE`/`HOLD` | named `"Mode"`, auto-added |
| `BindSetting` | key code `-1`, mouse `< -1` | `bind(int)`, `bindMouse(int)`, `isDown()`, named `"Bind"`, auto-added |
| `ActionSetting` | `Runnable` | clickable button; **not persisted** |

Interfaces `SliderSetting` (`fraction()`/`setFraction(float)`) and `ChoiceSetting` (`choices()`, `selectedChoice()`, `selectChoice(String)`) drive widget rendering. Visibility: `visibleWhen(BooleanSupplier)`, `visibleAlsoWhen(BooleanSupplier)` — arbitrary predicates, so settings can depend on modes or world state. `Setting.reset()` restores the captured `defaultTo(...)` value; `ColorSetting` overrides it to rebuild HSV state. The menu's **Restore Defaults** action calls this on every non-`BindSetting` so the opener cannot be locked away.

### Persistence

`ConfigManager` writes `<gameDir>/Saturn Client/configs/<name>.json` and `<gameDir>/Saturn Client/autosave.json`.

```json
{
  "version": 1,
  "modules": {
    "SomeModule": {
      "enabled": true,
      "settings": { "number:Delay:1": 250, "boolean:Check:1": true, "bind:Bind:1": 35 },
      "hud": { "horizontal": 0.0, "vertical": -1.0, "size": 1.0, "centered": false }
    }
  }
}
```

- Keys are `type:name:occurrence`; recognized types: `number`, `boolean`, `mode`, `color`, `bind`, `bind-mode`. `ActionSetting` is skipped.
- Every registered module is saved, enabled or not. Module key is `Class.getSimpleName()` — renaming a class loses old values unless a legacy remap is added in `ConfigManager.load()` (existing remaps: `StatsModule → WatermarkModule`, `DynamicIslandModule`/legacy `WatermarkModule → DynamicIslandModule`, `ElytraFlyModule → ElytraBoostModule`).
- Atomic save via `.saving-*.tmp` + `ATOMIC_MOVE`; loads validate version `1`, file size ≤ 1 MiB, no symlinks, filename `[A-Za-z0-9][A-Za-z0-9 _.-]{0,63}`.
- Two-phase load: collect plans → mute notifications → disable affected modules (except `ClickGuiModule`) → apply settings/placements → restore enabled flags → unmute.
- HUD placement bounds: horizontal `[0,1]`, vertical `[-1,1]`, size `[0.5,2.5]`.

`Friends` stores lowercase keys in a `TreeMap` in `<gameDir>/Saturn Client/friends.json`; `isFriend(Player)`, `toggle(Player)`, `list()`. `FriendsModule` exposes a persisted `Friend key` action edge (default G) and writes through this backend; `Targets.attackable(...)` and `TargetFinder.eligible(...)` read it for all target filtering.

`HudElement`/`PlacedHudElement` + `HudPlacement` implement draggable, scalable, edge-snapped HUD widgets. `HudOrder.raise(element)` moves a widget to the top; `GuiModuleListMixin` renders `HudOrder.ordered(modules)` each frame.

---

## 6. Rotation system (central shared service)

`SaturnClient.ROTATIONS` (`RotationManager`) mediates camera rotation, silent packet rotation, and server-confirmed rotation.

- Requests: `request(Rotation, maxDegreesPerTick, priority)`, `requestSilent(...)`, `requestExact(...)`, `forcePacketRotation(...)`, `holdLocalRotation(...)`, `lockUseRotation(...)`. Highest priority wins; equal priority is first-wins.
- Queries: `packetRotation()` (`usedRotation → forcedRotation → interactionRotation → currentRotation`, normalized near `serverRotation()`), `packetYaw/packetPitch`, `movementYaw`, `movementCorrection`, `hasHigherPriority(int)`, `isSilent()`.
- Lifecycle: `beginInputTick()` → requests → `beginTick()` → `apply(client)` → `acceptServerRotation(...)` on corrections; `clear()` on module disable.
- `RotationSettings` supplies the common `Speed`/`Rotation`/`Silent`/`Movefix`/`Movefix mode` settings; `RotationRaycast` revalidates that a chosen aim is actually aimable (`blocks`, `entities`, `traceHeldItem`, `interactionRotation`).
- `SilentMoveFix.correct` remaps 8-way input to the silent yaw; `RotationUtils.snapToSensitivity` keeps packet rotations server-legal.

Observed priority bands: `AutoExp -100`, `GrimSpeed -3`, `Omnisprint -2`, `Spinbot -1`, `Aimbot/Killaura 1`, `AutoMace 2`, `BowBot 3`, `BIC/AnchorAura/CrystalAura 4`, `AutoTrap/SafeAnchor 5`, `DiveMace 6`, `AutoCart 6`, `SafeCart 7`, `Clutch 9`, `Pearl modules 10`, `ElytraBoost glide 6`, `Freecam input 1000`.

---

## 7. Rendering architecture

Two independent submission paths:

1. **2D HUD** — `GuiModuleListMixin` at `Gui.extractRenderState` (after `Hud`): posts `OverlayRenderEvent`, then renders all `HudElement` modules in `HudOrder`. `GuiRendererMixin` splits draw ranges around blur/fade capture markers. `StreamProofModule.hideHud()` suppresses this whole pass; `hideNotifications()` separately gates `DynamicIslandModule`. `HudStreamProofMixin` hides even the vanilla HUD in `All client visuals` mode.
2. **World overlays** — `LevelRendererOverlaysMixin` at `submitEntities` TAIL submits, in order: `TrajectoryRenderer`, `TargetStrafeRingRenderer`, `TargetEspRenderer`, `CombatLagRenderer`, `EspModule.submitWorld`, `PlaceModule.submit`. `hideHud()` suppresses the first group and `hideEsp()` suppresses ESP boxes/glow.

Key APIs:

- `Renderer2D` — immediate submission facade: `fill/gradient/area`, `sdf`, `textures`, `text`, `clips`, `blur`, opacity scopes. All state is submitted to `GuiGraphicsExtractor` via `GuiGraphicsAccess`.
- `SdfPipeline` — rounded rects, borders, circles, shadows, docked area/polyline. `TexturePipeline` — `icon/image/iconRegion/roundedRegion`. `TextRenderer` — MSDF Inter font, `measure/measureWrapped/draw/drawColored/centered`, cached layouts.
- `BlurRenderer` + `Glass` — frosted glass captured through `GuiRendererMixin` and rendered in split draw ranges; gated by `PostProcessingModule.active()`.
- `PostEffectUtils.writeUniform`, `ShaderKernels.configureBlur`, `GlowSettings.configure`, `PostChainAccessor`/`PostPassAccessor` — post-chain uniform plumbing. `FogPass` coordinates fog/ambience chain swaps and deferred geometry. `HandShaderRenderer` handles mask → post → composite for hands/highlights.
- Animation: `FrameClock.nextDelta/approach/smoothStep`, `SpringAnimation`, `HudPopAnimation`, `HudRevealAnimation`, `DigitAnimation`, `AccentWave`.
- Themes: `Theme` (SATURN, HAUNT, COFFEE, SAKURA, GOON, CANDY, FROST) and `ThemeColors`; the GUI reads the theme from `ClickGuiModule`.
- Client menu: `ClickGuiModule` (Right Shift) opens `dev.saturnclient.gui.fc27.FcScreen` for `Menu Style = Modern Saturn Client` (default) and `dev.saturnclient.gui.screens.OgModernScreen` for `OG Saturn Client`. Both are bound to live `ModuleManager.modules()` and `Setting<?>` objects; the modern screen uses `FcCatalog`/`FcModule`/`FcSetting`/`FcMenuState`, while the OG screen is a warm brown/gold fixed-layout panel with category rail, module list and inline settings. The inert FC27 demo `catalog.json` was deliberately not copied. Visible branding is `SATURN` / `CLIENT MENU` in Modern and `SATURN CLIENT` in OG.
- FC27 visual plumbing: `FcAssets` loads only font atlas JSON from `assets/saturnclient/fc27/`; `FcInk`/`FcType` submit through `Renderer2D`, `SdfPipeline` and `TexturePipeline`; `FcPipelines` adapts the glyph shader to `POSITION_TEX_COLOR` (`UV0` at location 1, `Color` at location 2). The live background uses `BlurRenderer.backdrop(...)` with a flat dark fallback when post-processing is inactive. Fonts, atlases, TTFs, `OFL.txt`, `provenance.json`, shaders and notices are retained under `assets/saturnclient/...` and `licenses/fc27/`.
- GUI screen stack: `FcScreen` and `OgModernScreen` handle their respective client-menu styles (tabs/rail, search, favorites, selection, setting edits, bind capture, HUD editor shortcut, resize, Escape). `ClickGuiScreen` remains only as the embedded HUD-only panel inside `HudEditorScreen`; `HudChatOverlay`, `ConfigPanel` and `MenuText` are unchanged.

---

## 8. Mixin conventions

`saturnclient.client.mixins.json` currently lists 107 mixin/accessor/invoker classes. Every injection must match at least one site (`defaultRequire: 1`), so the mapping and descriptor are effectively pinned to 26.3.

Four gating styles:

1. **Self-gating module method** (preferred): mixin calls `SaturnClient.MODULES.get(X.class).method(...)`; the module checks `isEnabled()`.
2. **Inline enable check**: `if (!module.isEnabled()) return original;`.
3. **Event fan-out**: the mixin posts an event; subscribers gate themselves.
4. **Shared state indirection**: `SaturnClient.ROTATIONS`, `GameConnection.activeOnClientThread`, identity checks (`(Object) this == Minecraft.getInstance().player`).

Common fragile points: exact `INVOKE` descriptors and ordinals (`MinecraftCombatInputMixin` ordinal 0, `FirstPersonHandViewMixin` pushPose ordinal 0), `@Final` field mutation (`ServerboundUseItemPacketRotationMixin`), inner-class targets (`PacketProcessor$ListenerAndPacket`, `ClientClockManager$ClientClockInstance`, `DeltaTracker.Timer`), constant matching (`intValue=4` in `startUseItem`, `1.5`/`0.1` in firework tick), hardcoded physics/protocol constants, unused accessors (no compile-time consumer to catch drift), and `@Unique` state that must be cleared on every return path.

**Any new mixin class must be added to the `client` array of `saturnclient.client.mixins.json`.**

---

## 9. Shared utility API surface

| Domain | Classes / entry points |
| --- | --- |
| Targeting | `TargetFinder.nearest/sorted/eligible/hitboxDistanceSqr`, `Targets.attackable/visible/hurtReady/latencyTicks/bot`, `CombatTargets.report/current` |
| Combat math | `AttackUtils.attack/piercingAttack/aimPoint/isInRange`, `EnemyRaycast.trace`, `MeleeDamageEstimate`, `AnchorDamage.*`, `CriticalHitTiming`, `ShieldBlockUtils`, `ShieldStates`, `WebCatchPrediction` |
| Rotation | `RotationManager`, `Rotation`, `RotationUtils.lookAt/yawDifference/snapToSensitivity/nearestPoint`, `RotationRaycast`, `RotationSettings`, `SilentMoveFix`, `MoveFix`, `RotationMode` |
| Projectiles | `ProjectileTrajectory.trace`, `BlockCollisions`, `HeldThrow.find/velocity`, `WeaponShot.preview/motion/inherited/SPAWN_OFFSET` |
| World / placement | `BlockPlacement.find/matches/placeableItem`, `BlockInteractionController<T>`, `PlacedFluidTracker`, `FallPrediction`, `OrbitMovement`, `PushOrbitPlanner` |
| Player / inventory | `Gameplay.canAct/focused/inMenu`, `SlotSelection.begin/owns/select/complete`, `AttributeSwap.swap/attackWithSlot`, `InventoryUtils.findHotbar/findInventory`, `GrimItemUse`, `ServerMoves`, `LatencyTracker`, `HorizontalSpeed`, `FakePlayerEntity` |
| Network | `TimedPacketQueue<T>`, `IncomingPacketDelay`, `CombatLagPackets`, `CombatLagPolicy`, `GameConnection`, `PostMonitor` |
| Time | `GameTime.nanos()` (scaled by `TimerModule.multiplier()`), `DeltaTrackerTimerMixin` divides vanilla tick duration by the same multiplier |
| Rendering | `Renderer2D`, `SdfPipeline`, `TexturePipeline`, `TextRenderer`, `ClipStack`, `BlurRenderer`, `Glass`, `EspProjection`, `ScreenSpaceLine`, `DistanceScale`, `PixelSnap`, `GuiViewport`, `UiScale`, `HandShaderRenderer`, `CombatLagRenderer`, `TargetEspRenderer`, `TrajectoryRenderer`, `TargetStrafeRingRenderer`, `CapeTexture`, `CapeCloth` |

---

## 10. Single-player implications

The framework was built for multiplayer (packet lag, velocity, anti-bot, silent rotations, hurt sync). In a **single-player-only** client:

- Network modules (`FakeLag`, `Backtrack`, `KnockbackDelay`, `Velocity`, `AntiBot`, `AntiResourcePack`, `Optimizer` socket tuning) have no useful target or server to desync from. Their packet mixins can stay registered (they self-gate) but should not be used as the basis for new SP features.
- Rotation arbitration, `SlotSelection`, `BlockInteractionController`, `FallPrediction`, projectile solvers, damage estimates, renderer/HUD systems, and the event bus are all equally valid in SP and are the best building blocks.
- `FakePlayerModule` is explicitly a local damage-testing dummy and works in SP.
- `GameTime.nanos()` and `TimerModule` remain useful for local animation/timing; `Gameplay.canAct` and `focused` guards still apply.

---

## 11. Adding a new module — checklist

1. Create `src/main/java/dev/saturnclient/systems/modules/<category>/XModule.java`; extend `Module` (or `implements PlacedHudElement` for a draggable HUD).
2. `super("X", "description", Category.X)` — omitting category silently uses `RENDER`; names must be unique case-insensitively.
3. Declare settings with `private final <Type> s = addSetting(new <Type>(...))`; use `visibleWhen`/`visibleAlsoWhen`, `onChanged`, `bounded()`, `RaycastSetting` where appropriate; `ActionSetting` for buttons.
4. Behaviour hooks: `onEnable/onDisable`, `tick`, `tickInput`, `alwaysListening`, `announcesToggle`, `delayRemaining/delayLimit`. Events via `@EventHandler` methods.
5. Register in `ModuleManager.init()` at the position that sets tick/GUI order. Pre-construct into a local if other classes need the instance.
6. Only for vanilla interception: add a mixin under `dev.saturnclient.mixin` **and** its simple name to `saturnclient.client.mixins.json`.
7. Config is automatic; no manual edits. Rename requires a legacy remap in `ConfigManager.load()`.
8. Binds are automatic via `Module.bind()`/`bindMode()`.
9. New `Category` constants need `assets/saturnclient/icons/clickgui/<slug>.png`.

---

## 12. Known inconsistencies (useful when debugging)

- `ConfigManager` skips restoring `ClickGuiModule.enabled`, but restores its settings.
- `DynamicIslandModule.render()` force-enables itself; `HudEditorModule` disables itself immediately (command-style).
- `MenuBackdrop` WIP: title/loading mixins call `reset()` on close, so the "continuous" reveal actually restarts; it is the only visual path not theme-driven.
- `TimerModule` scaling is applied to `GameTime.nanos()` even when paused; `AntiBotModule`/`PostMonitor` still use wall clock.
- Several accessors are unused (`MoveEntityPacketAccessor`, `ClientLevelPredictionAccess`, `LivingEntityJumpDelayAccess`, `EntityStuckAccess`), so Vanilla renames will not surface as compile errors.
- `AutoTotemModule` input suppression uses *sent* packets (`ServerboundPlayerInputPacket`), not current key state.
- `BrutalModule.kills` is static for the session; `FakePlayerModule` uses a fixed entity id `-1337420`.
- `NormalVelocity` at 0/0 (default) cancels all self motion packets while enabled.
- `CapeModule` physics uses an 11×25 Verlet cloth at fixed `1/120f` steps; `Quality` is persisted even when hidden.
