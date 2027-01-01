# Module catalogue â€” what every module actually does

> **Saturn Client beta.** This catalogue documents local behaviour and
> reducing mechanical mismatches, not guaranteed anticheat bypasses. Nothing here is verified in live play unless the
> beta tester explicitly tested it. See [`BETA_STATUS.md`](BETA_STATUS.md) for checked and unchecked items.

Companion to [`ARCHITECTURE.md`](ARCHITECTURE.md). The sections below describe the longer-standing modules in detail; the table at the end lists every module registered in `ModuleManager`.

**Conventions used throughout:**

- Every module extends `Module`, has `Bind = None` and `BindMode = Toggle` unless stated, is registered in `ModuleManager.init()`, and persists via `ConfigManager`. Modules start **disabled** unless stated (`CinematicMenuModule` and `FriendsModule` are enabled by default).
- `RS` = `RotationSettings`: `Speed` 100 (1â€“100, bounded), `Rotation` Linear/Interpolated, `Silent` true, `Movefix` true, `Movefix mode` Silent/Strict. `BIC` = `BlockInteractionController<T>`: `Place delay` 1 (0â€“20), `Switch delay` 1 (0â€“20) plus `RS` (many placement modules call `setDefaultDelays(0, 0)`).
- `Raycast` = `RaycastSetting` (`Normal`/`Target`): `Target` means "ignore walls for entity selection" and "restrict the block ray to the intended block".
- `HeartsSetting` values are half-hearts; `SecondsSetting` values are tenths of a second; `MillisecondsSetting` values are ms.
- FRIENDS, `StickyTargetModule` and `AntiBotModule` feed `TargetFinder`/`Targets` globally, so they influence almost every combat module.
- "Reinterpret" lines are alternate module concepts that reuse the same mechanism (expanded in [`MODULE-IDEAS.md`](MODULE-IDEAS.md)).
- Every registered module has a real, module-specific `description()` string. The FC27-derived client menu shows that string verbatim in its detail panel; no placeholder or inert demo catalog is involved.

---

## Combat

### `AntiBotModule` â€” player-bot scoring filter
- *Settings:* `Score needed` 2 (1â€“6); flags: Missing from tab, Copied name, Impossible stats, No gamemode, Odd name, Ground spoofing, No skin, Zero ping, Never swings, Untouched, Just spawned, Stays close.
- *Mechanism:* `AntiBotTracker` caches bodies by entity id/UUID and tab listings by UUID. `score()` adds +2 for missing tab, copied name, impossible stats; +1 for each other enabled check. `isBot()` = score â‰¥ threshold. Evidence comes from player-info updates, move packets (ground-spoof detection), swing/remove packets and attacks.
- *Wiring:* `alwaysListening()`; `ClientPacketListenerAntiBotMixin`; `AttackEvent` 40. Consumed by `Targets.bot()` â†’ `Targets.attackable()`, so every combat module inherits the filter.
- *Note:* "Missing from tab" alone reaches the default threshold; tracker has no TTL; `zeroPing` uses wall clock, not `GameTime`.
- *Reinterpret:* generic "trust score" gate for any automation; standalone ground-spoof detector.

### `StickyTargetModule` â€” lock automation to the last attacked player
- *Settings:* `Duration` 3.0 s (1.0â€“5.0).
- *Mechanism:* `AttackEvent` 50 stores level + entity id + expiry (`GameTime.nanos()`); `allows(Entity)` rejects other players while locked; lazy expiry on lookup. `DiveMaceModule` calls `attacked(...)` to lock its dive target.
- *Wiring:* consulted from `TargetFinder.eligible` and `AttackUtils.attack`.
- *Note:* players only; world change/death/spectator clears it; does not rotate or force targeting.
- *Reinterpret:* cross-module target memory for non-player entities; HUD target source.

### `AimbotModule` â€” silent aim assist, no attacks
- *Settings:* `Range` 3 (1â€“6), `FOV` 360, `Raycast`, `Aim inset` 25% (Multipoint), `Aim mode` Multipoint/Head, `RS`.
- *Mechanism:* `tick()` â†’ `TargetFinder.nearest` with hitbox distance + yaw FOV; `AttackUtils.aimPoint(target, eyes, head, inset/200)`; `SaturnClient.TARGETS.report`; rotation request priority 1.
- *Note:* FOV is yaw-only; `Target` mode aims through walls; `onDisable()` clears rotations.
- *Reinterpret:* shield-facing assist; projectile-aim front-end.

### `BowBotModule` â€” solves bow/crossbow aim; does not fire
- *Settings:* `Predict`, `Raycast`, `RS` (priority 3).
- *Mechanism:* `WeaponShot.ready` gate; 16-step iterative solver (`SOLVER_TOLERANCE=0.1`) over elevation angle with `ProjectileTrajectory.trace` through an empty environment, then real `BlockCollisions` verification with a 0.3 margin; centre + 5 rows Ã— Â±side aim grid.
- *Constants:* bow draw 2 ticks, crossbow 1, max flight 200, drag 0.99.
- *Note:* horizontal lead only; solver ignores world blocks but final `reaches()` includes them.
- *Reinterpret:* trident/potion/generic ballistic solver; incoming-arrow dodge advisor.

### `KillauraModule` â€” rotate to and attack nearby players
- *Settings:* `Crit mode` Off/Smart/Strict, `Sword cooldown` 90%, `Item cooldown` 100%, `Range` 3, `FOV` 360, `Raycast`, `Aim inset` 25%, `Aim mode`, `RS`.
- *Mechanism:* `tick()` aims (priority 1), `tickInput()` attacks using `client.hitResult` (Normal) or `EnemyRaycast.trace` against the interaction rotation (Target); cooldown via `getAttackStrengthScale(0)`; `CriticalHitTiming` for smart/strict crits.
- *Wiring:* skips while `AutoTrapModule.trapping(client)`; `MultiActionsModule.attackWhileUsing`.
- *Note:* Normal mode attacks the raw crosshair, independent of silent aim.
- *Reinterpret:* pause-gate protocol for conflicting actions; cooldown-aware weapon cycler.

### `TriggerbotModule` â€” attack whatever is under the crosshair
- *Settings:* `Crit mode`, `Sword cooldown`, `Item cooldown`, `Raycast`.
- *Mechanism:* same attack pipeline as Killaura but no rotation of its own; Target mode traces nearest player with `EnemyRaycast`.
- *Reinterpret:* crosshair-confirmation autoclick for arbitrary entity types.

### `SilentAimModule` â€” redirect missed swings to a valid target
- *Settings:* `Range`, `FOV`, `Only on miss`, `Rotation priority`, `Attack delay`, `Ignore when AutoTrap trapping`.
- *Mechanism:* on a missed swing it selects the best visible, non-friend target through `TargetFinder.eligible`, requests a silent rotation through `RotationManager`, and attacks through `AttackUtils` so the packet rotation and entity id stay consistent. `AttackUtils.attack(...)` also has a defensive friend guard. `SaturnClient.TARGETS.report` keeps the HUD target in sync.
- *Wiring:* respects attack cooldown and `SlotSelection`; pauses while AutoTrap is trapping when configured.
- *Reinterpret:* missed-input correction layer for any melee attack source.

### `StunCobModule` â€” shield break â†’ lift â†’ cobweb combo
- *Settings:* `Range`, `FOV` (0â€“360 degrees, default 360), `Shield check`, `Double-click delay`, `Shield break delay`, `Lift time`, `Web delay`, `Switch delay`, `Cooldown`, `Pause other traps` (forced on).
- *Mechanism:* detects a shielding target in range and inside the configured yaw cone, holds `SlotSelection` ownership for the whole chain, and swaps to a hotbar axe on `AttackEvent` immediately before each attack packet using Shieldbreaker's `AttributeSwap` pattern. It tracks a short lift window on that target and places a cobweb at the predicted peak through `WebCatchPrediction`/AutoWeb-style geometry. The cobweb slot is selected only when placing; placement waits `Switch delay` and validates the full-world first block hit at `packetRotation()`, so an occluding block prevents the placement instead of causing a rotation mismatch. The original slot is restored only after a tick boundary following the actual `useItemOn` packet. Every target lookup uses `TargetFinder.eligible`/`Targets.attackable`, so friends are excluded.
- *Wiring:* uses explicit rotation priority, reports the target to `SaturnClient.TARGETS`, and keeps slot ownership through the chain so AutoTrap/AutoWeb cannot change the held item between the axe hits and the cobweb.
- *Reinterpret:* shield-break combo driver; predictive web interception for launched entities.

### `CriticalsModule` â€” force critical hits
- *Settings:* `Mode` Legit/Custom, `Radius` 3 (Legit only).
- *Mechanism:* Legit injects jump via `InputEvent` 50 when `CriticalHitTiming.lastCriticalTick()` predicts a free-fall window; Custom sends `Pos` at `y+0.0625` and `y+0.001` on `AttackEvent` 70 and restores on `PostAttackEvent` 10.
- *Wiring:* `alwaysListening()`; excludes liquids, climbables, elytra, blindness, levitation, etc.
- *Note:* Custom does not require a nearby player; sprint is stopped/restored around the packet pair.
- *Reinterpret:* attack-strength-aware crit gate for any attack source; fall-timing predictor for mace.

### `ShieldbreakerModule` â€” swap to an axe for one attack
- *Settings:* `Swap back delay` 2.
- *Mechanism:* `AttackEvent` 60 checks `ShieldBlockUtils.wouldBlockAttack` (displayed/latest/server head yaw Â±25Â°); `AttributeSwap.swap` to a hotbar axe; `PreTickEvent` 160 restores after delay.
- *Wiring:* `alwaysListening()`; `SlotSelection.isOwned()` guard.
- *Note:* restore tick is computed from a counter that only advances in the always-listening tick handler.
- *Reinterpret:* generic counter-play swap (pearl-block, trident knockback).

### `SpearSwapModule` â€” Lunge-spear piercing combo
- *Settings:* `FastSpear` false, `Attacks` 1, `Swap back delay` 2, `Cooldown` 0; HOLD mode repeats.
- *Mechanism:* `AttributeSwap.attackWithSlot` + `AttackUtils.piercingAttack` Ã—N; requires `ItemTags.SPEARS`, `Enchantments.LUNGE`, `DataComponents.PIERCING_WEAPON`; restores original slot.
- *Note:* TOGGLE mode is one-shot; `FastSpear` skips the normal cooldown.
- *Reinterpret:* enchanted-weapon macro engine (Lunge â†’ Fire Aspect â†’ Breach).

### `AutoMaceModule` â€” fall-mace strikes with optional axe shield break
- *Settings:* `Shield breaker` true, `Switch delay` 1, `Swap back delay` 2, `Range` 6, `FOV` 360, `Raycast`, `Aim mode`, `RS` (priority 2).
- *Mechanism:* `canSmash()` needs fallDistance â‰¥1.5, downward motion, no elytra; aims via `TargetFinder`; validates with `EnemyRaycast.trace`/`RotationRaycast.traceHeldItem` using packet rotation when silent; `AttributeSwap` axe then mace; `isInHeldItemRange()` snapshots pre-swap `ATTACK_RANGE` for one tick.
- *Note:* `Swap back delay` min 1 makes the 0-delay branch dead; elytra flight excluded.
- *Reinterpret:* generic attribute-aware weapon combo engine.

### `DiveMaceModule` â€” elytra takeoff â†’ climb â†’ dive â†’ mace â†’ recover state machine
- *Settings:* `Height` 10 (3â€“15), `Swap mode` Vanilla/Click, `Shield breaker`, `Switch delay`, `Swap back delay`, `Raycast`, `RS` (glide priority 6).
- *Mechanism:* states `IDLE â†’ TAKEOFF â†’ CLIMB â†’ DIVE â†’ STRIKE â†’ RECOVER`; rocket timing uses ping (`tick + ping/50 + 5`); `predictedPoint` leads the target by up to 20 ticks; Click mode sends `ContainerInput.SWAP` on container slot 6 and zeroes directional input; input/jump injection via `InputEvent` 65.
- *Wiring:* `alwaysListening()`; `ElytraBoostModule.hasRocket`, `StickyTargetModule.attacked`, `LocalPlayerInputAccess`.
- *Note:* `MAX_TAKEOFF_TRIES=4`, `TAKEOFF_TIMEOUT=40`, retry 100 ticks; rescue/restore handles interrupted strikes.
- *Reinterpret:* delivery system for other elytra-carried attacks; standalone rocket-assist.

### `VelocityModule` â€” container for three knockback modes
- *Settings:* `Mode` Custom/Jump Reset/Minemen plus all mode settings (flattened via `addSetting`); per-mode visibility via `visibleWhen(() -> module.selected(this))`.
- *Modes:*
  - `NormalVelocity` ("Custom"): `Horizontal` 0%, `Vertical` 0% â†’ `movement.multiply(h,v,h)`; 0/0 cancels `handleSetEntityMotion` entirely (default behaviour when enabled).
  - `JumpResetVelocity`: `Chance` 100%, `Jump cooldown` Off/Ticks/Hits, `Ticks until jump` 2, `Hits until jump` 2; fires on `hurtTime == 9` + onGround + sprinting via `InputEvent` 10.
  - `MinemenVelocity`: no settings; `hurtTime > 0 && !onGround` â†’ `deltaMovement.multiply(0.01, 1, 0.01)` in `PreTickEvent` 110.
- *Wiring:* `ClientPacketListenerVelocityMixin` (cancel + `@ModifyExpressionValue` on motion and explosion knockback).
- *Reinterpret:* pluggable inbound-motion mutator SPI; explosion-only mode.

### `AutoAnchorModule` â€” charge/detonate the anchor under the real crosshair
- *Settings:* `Place delay` 1, `Switch delay` 1, `Explode slot` 1 (bounded).
- *Mechanism:* `tickInput()`; raw `client.hitResult`; `SlotSelection.begin/select/syncCarriedItem`; `SafeAnchorModule.busy/allowsDetonation`; `waitingForRemoval` up to 10 ticks; restores explode slot on disable.
- *Note:* no silent rotation â€” cannot be driven by another module's aim.
- *Reinterpret:* generic "look-at tool use + safe restore" wrapper.

### `AnchorAuraModule` â€” place/charge/detonate anchors beside enemies
- *Settings:* `Explode slot` 1, `Explode delay` 1, `Raycast`, `BIC` (priority 4, moving target, keep aim).
- *Mechanism:* predicts enemy occupancy 3 ticks; scans existing anchors in inflated AABB first, then 6 support faces around the predicted box; `AnchorDamage.blastDamage > 1`; yields to `CrystalAuraModule.potential(client)`; `SafeAnchor` gates detonation.
- *Wiring:* `alwaysListening()`; `ManualUseEvent` 36, `TickBoundaryEvent` 36.
- *Reinterpret:* bed-aura variant; predicted-escape-volume trap layer.

### `CrystalAuraModule` â€” damage-optimised end-crystal placement/breaking
- *Settings:* `Break delay` 1, `Max self damage` 4 hearts, `Raycast`, `Hurt sync` true, `BIC` (priority 4, no camera fallback).
- *Mechanism:* candidate scan within `ceil(reach)+1`; obsidian/bedrock base or placeable obsidian; `AnchorDamage.crystalDamage` with predicted target offset; ranking drops candidates <75% of best, prefers non-obsidian if within 1.15Ã—; 5Ã—5 face sampling for `closestAim`; dead-crystal prediction with RTT timeout; yields to `AnchorAura`.
- *Wiring:* `alwaysListening()`; `ManualUseEvent` 37, `TickBoundaryEvent` 37, `IncomingPacketEvent` 37; `EntityRemovalInvoker` to revive predicted removals.
- *Note:* `Hurt sync` uses `Targets.hurtReady` (hurtTime â‰¤ 1 + latency ticks).
- *Reinterpret:* TNT-cart aura; generic smart-placement optimizer.

### `AutoCrystalModule` â€” crosshair crystal place/break with optional obsidian base
- *Settings:* `Switch delay` 1, `Place delay` 1, `Break delay` 1, `Obby` false.
- *Mechanism:* entity hit â†’ `AttackUtils.attack`; block hit on valid base â†’ place crystal; otherwise optional obsidian base once per enable; direct slot set after `!SlotSelection.isOwned()`.
- *Note:* uses raw crosshair, not silent rotation.
- *Reinterpret:* manual-to-aura bridge; contextual base placer.

### `SafeAnchorModule` â€” shield the player from anchor blasts; detonation veto
- *Settings:* `Mode` Smart/Always, `Min damage` 4 hearts, `Max damage` 12 hearts, `Raycast`, `BIC` (priority 5).
- *Mechanism:* plan cached per frame; enumerates 3Ã—3 glowstone spots; scores by `AnchorDamage.blastDamage(player, anchor, spot)` and enemy blast; `blocksBlast` when improvement â‰¥0.5; `allowsDetonation(client, anchor)` and `busy(client)` are the public veto API; `usable(state)` is reused by other placement modules.
- *Note:* in dimensions where `RESPAWN_ANCHOR_WORKS` is true it does nothing.
- *Reinterpret:* general "safe action veto" protocol; damage-improvement placement optimizer.

### `AutoTrapModule` â€” cobweb/wall/roof box or auto-obsidian trap around a nearby player
- *Settings:* `Auto Obsidian` false, `Water placement` Any/Above/Under (default `Any`), `Debug states` false, `Head web` true (hidden while `Auto Obsidian` is on), `Jump` true, `Raycast`, `BIC` forced 0/0 (priority 5). `restoreAfterUse()` is false, `holdSelection()` and `keepAimingBetweenInteractions()` are true.
- *Mechanism:* victim selected through walls and locked by UUID/position while the state machine runs; the footprint is derived from the player AABB. Normal mode orders feet web â†’ head web â†’ lower/upper walls â†’ roof â†’ optional roof helper, with `wantsJump` for spots only reachable from `eyes+(0,1,0)`; `InputEvent` 70 injects jump and `trapping()` stays true 10 ticks to pause Killaura. The jump helper is tracked per jump instead of suppressing every helper for a global 12-tick window.
- *Auto Obsidian:* runs explicit stages â€” resolve target, equip lava, place lava at feet, verify, place lava at head, verify, equip water, place water, verify, then optional obsidian walls/roof only after the liquid stage succeeds. `Above` places water in the block above the head; `Under` places water at the feet or nearest replaceable block below; `Any` picks the first geometrically valid option. Buckets go through `BlockInteractionController.useHeldItem(...)` because MC 26.3 `BucketItem` uses `use(...)`, not `useOn(...)`; selection and silent aim are held while the plan executes. Stages cancel on target death, world change, out-of-range, or friend-state change.
- *Note:* victim ignores walls even in Normal mode. The auto-obsidian plan needs available lava/water buckets and a valid side column for the chosen water placement; if no flow can be planned it falls back to the web/wall/roof plan.
- *Reinterpret:* configurable `AutoCage`; generic jump-assisted placement planner; fluid-flow construction planner.

### `CartAuraModule` â€” rail + TNT cart + flame-bow high-arc shot combo
- *Settings:* `Raycast`, `BIC` forced 0/0 (priority 5).
- *Mechanism:* spots around enemy; draw-time scan 3â†’20; `highArc` scans 88Â°â†’20Â° then 12 bisections; release only when server rotation within 1Â° of aim; `armedSpot` prevents re-placing while arrow flies; `arrowInFlight()` scans 48 blocks.
- *Note:* no extra settings â€” all tuning is constants.
- *Reinterpret:* generic place-then-trigger combo scheduler.

### `AutoCartModule` â€” predict burning-arrow landing, place rail/cart there
- *Settings:* `Raycast`, `BIC` forced 0/0 (priority 6).
- *Mechanism:* finds owned burning arrows within 96 blocks; `ProjectileTrajectory.trace` 200 ticks; converts impact normal to landing pos; rail spot needs 1-tick lead, rail+cart 2 ticks; `SafeCartModule.busy()` guard; exposes `incoming(client)`.
- *Reinterpret:* "place block under predicted projectile impact" for any projectile.

### `SafeCartModule` â€” block an incoming TNT-cart blast
- *Settings:* `Min damage` 4 hearts, `Raycast`, `BIC` forced 0/0 (priority 7).
- *Mechanism:* dangers = nearby `MinecartTNT` + `AutoCartModule.incoming`; `AnchorDamage.cartHealthDamage`; candidate 3Ã—3 spots scored by post-shield damage; `crossesPath` protects the friendly arrow corridor; exposes `busy(client)`.
- *Reinterpret:* generic defensive auto-block layer for crystals/skulls.

### `AutoTotemModule` â€” keep a totem in offhand/hotbar
- *Settings:* `Mode` Normal/Grim, `Offhand` true, `Silent` false, `Hotbar slot` 0, `Delay (ms)` 100, `Mouse speed` 12, `Close delay` 150, `Candidates` 4, `Mouse movement` true, `Lock mouse` true.
- *Mechanism:* opens/adopts `InventoryScreen` (or silent-open), picks a totem slot (nearest-to-cursor candidates), hovers via `AbstractContainerScreenInvoker` + SDL cursor warping, sends `ContainerInput.SWAP`, closes after delay. Input suppressed via `InputEvent` at `Integer.MAX_VALUE`, `MinecraftCombatInputMixin`, `KeyboardHandlerSilentInventoryMixin`, `MouseHandlerFreecamMixin`.
- *Wiring:* `locksMouse()`, `holdsInput()`, `silentBusy()` are consumed by several mixins.
- *Note:* `still()` checks packets actually sent; `silentBusy()` is gated by Grim-specific handling.
- *Reinterpret:* generic silent inventory transaction backend; "safe action window" contract.

### `HoverTotemModule` â€” hover a totem in a GUI, then swap it in
- *Settings:* `Offhand` true, `Hotbar slot` 0, `Delay (ms)` 100.
- *Mechanism:* only in `AbstractContainerScreen`; requires empty carried stack, no mouse buttons down, player-inventory slot containing a totem; dwell by `(screen, slot, destination)`; `handleContainerInput(..., ContainerInput.SWAP, player)`.
- *Note:* offhand has priority; dwell restarts on any target change.
- *Reinterpret:* hover-to-equip for any item; GUI automation primitive.

### `BacktrackModule` â€” hold inbound packets for a stale, reachable hitbox
- *Settings:* `Target` Attack/Range/Adaptive, `Min delay` 100 ms, `Max delay` 150 ms, `After hit` 1000 ms, `Min range` 1, `Max range` 4, `Flush on hurt`, `Show box`.
- *Mechanism:* `IncomingPacketDelay` (cap 16384) cancels packets via `IncomingPacketEvent` 30; tracks virtual server position with `VecDeltaCodec`; random delay then ramped release over `Release time`; `CombatLagPolicy.backtrack/adaptiveBacktrack` gates (â‰¤ max+1 server, displayed in range, +0.02 epsilon).
- *Wiring:* `alwaysListening()`; `AttackEvent` 20; `serverBox()` for rendering; `KnockbackDelayModule` calls `flushAll()`.
- *Note:* 150 ms post-flush cooldown; `reset()` drops target but not `resumeAt`.
- *Reinterpret:* lag-compensated aim assist targeting `serverBox()`; reach-validation gate.

### `FakeLagModule` â€” delay outbound movement packets during fights
- *Settings:* `Mode` Dynamic/Constant, `Min delay` 200 ms, `Max delay` 350 ms, `Cooldown` 150 ms, `Range` 6, `Show box`, `Flush on swing`.
- *Mechanism:* `TimedPacketQueue<Outgoing>` (cap 2048) at `Connection.sendPacket` HEAD; terminal/attack/use/chat/keepalive packets flush; Dynamic requires a nearby attackable player and `CombatLagPolicy.fakeLag` check; release via `ConnectionLagAccess.saturn$sendQueuedPacket` with `releasing` re-entrancy guard; `discard()` fails pending Netty callbacks.
- *Wiring:* `AttackEvent` 10, `IncomingPacketEvent` 10; `isQueued(packet)` consulted by `ConnectionRotationMixin`.
- *Note:* queued packets never reach `Connection.send`-based mixins.
- *Reinterpret:* generic outbound packet scheduler with allow/flush lists.

### `KnockbackDelayModule` â€” hold inbound packets after being hit
- *Settings:* `Mode` Always/Range/Attack, `Min delay` 250 ms, `Max delay` 400 ms, `Release time` 300 ms, `Cooldown` 500 ms, `Show box`.
- *Mechanism:* `IncomingPacketDelay`; triggers on always/nearby player/recent attack (150 ms window); ramped release; `serverBoxes()` shifts rendered hitboxes; flush on corrections/world change.
- *Wiring:* `IncomingPacketEvent` 20, `PreTickEvent` 40, `AttackEvent` 60; flushes `BacktrackModule.flushAll()` on start.
- *Reinterpret:* packet-class-selective lag; server-position debug overlay without delay.

### `SprintResetModule` â€” reset sprint after a successful hit
- *Settings:* `Mode` SprintTap/WTap, `Chance` 100%, `Hurt time` 10, `Resprint ticks` 0 (SprintTap), `Delay ticks` 0 + `Release ticks` 1 (WTap), `Only forward` true, `Only on ground` false, `Not in water` true.
- *Mechanism:* `AttackEvent` 60 checks the hit living entity (`target.hurtTime â‰¤ min(Hurt time + latency ticks, 10)`), requires the player to be sprinting and not riding/flying, applies the optional ground/water/forward-input gates, then rolls `Chance`. SprintTap marks a window from `tickCount + 1` to `+1+Resprint ticks` and `LocalPlayerSprintResetMixin` makes `canStartSprinting` return false during it. WTap blanks all four directional bits for `Delay ticks â€¦ +Release ticks` through `InputEvent` 10 while preserving jump/shift/sprint.
- *Wiring:* windows are cleared in `onEnable()`/`onDisable()`; `blocksSprint(LocalPlayer)` is the public SprintTap gate.
- *Note:* windows are raw `tickCount` intervals, not `GameTime`; an entity that is not `LivingEntity` never triggers a reset.
- *Reinterpret:* hit-triggered input-gap primitive for any action; generic "resprint after event" scheduler.

### `PearlCatchModule` â€” throw pearl straight up, wind-charge catch
- *Settings:* `Switch delay` 1, `Throw delay` 1, `RS`.
- *Mechanism:* two-stage `SlotSelection`; forces rotation to yaw/current pitch âˆ’90; requires current, server **and** packet pitch â‰¤ âˆ’89.5; throws pearl then wind charge; 2400-tick abort.
- *Note:* second throw reuses original yaw; if a rotation source never converges it idles to the cap.
- *Reinterpret:* generic "throw A â†’ switch â†’ throw B" pipeline; triple-rotation gate as aim precondition.

### `PearlGrapplerModule` â€” ballistic pearl onto a moving player
- *Settings:* `Range` 32 (4â€“64), `Switch delay` 1, `Throw delay` 0, `Swap back delay` 1, `Predict`, `Raycast`, `RS` (priority 10).
- *Mechanism:* tracks target positions; `predictPath()` integrates player motion with collision and step-up over 4 stale ticks; 16-step solver with pearl drag 0.99; `reaches()` re-traces with real collisions; temporarily writes `player.setYRot/setXRot` around `useItem`.
- *Note:* `TIMEOUT=40` < `MAX_FLIGHT_TICKS=100`, so long solutions may never throw.
- *Reinterpret:* reusable ballistic lead solver; target-motion predictor.

### `KeyPearlModule` / `KeyWindModule` â€” bind-activated throw macros
- *Base:* `KeyThrowModule` (abstract) â€” `Throw delay` 1, `Swap back delay` 1.
- *Mechanism:* `SlotSelection.begin/select/syncCarriedItem`; `holdLocalRotation(client, false)`; `gameMode.useItem`; predicted swing; self-disables after restore. Pearl â†’ `Items.ENDER_PEARL`, Wind â†’ `Items.WIND_CHARGE`.
- *Note:* fire-and-forget, not continuous; any failed step turns the module off.
- *Reinterpret:* add `KeyGap`, `KeyFirework`, `KeyBoat`, `KeyChorus` by subclassing.

### `AntiBotTracker` (helper, not a module)
- Caches per-entity `Body` (uuid, hitByYou, swung, wandered, groundSpoofs) and per-UUID `Listing` (skin, gameMode, ping, listedAt). Used exclusively by `AntiBotModule`.
- *Reinterpret:* general player-telemetry cache for HUD/debug overlays.

---

## World (declared `Category.PLAYER`)

### `AutoDrainModule` â€” drain water/lava or cobweb over liquid
- *Settings:* `Ignore self`, `Raycast`, `BIC`.
- *Mechanism:* scans source fluids in reach; `PlacedFluidTracker` excludes self-placed fluid; bucket path uses `SOURCE_ONLY`, cobweb path needs a solid support face; camera fast-path.
- *Wiring:* `BucketAutoDrainMixin`, `PreTickEvent` 190.
- *Reinterpret:* self-placement exclusion tracker for any block automation.

### `AutoWebModule` â€” catch launched players with webs
- *Settings:* `Raycast`, `BIC`.
- *Mechanism:* launch detection (`hurtTime > 0 && motion.y > 0.03` â†’ 20-tick window); `WebCatchPrediction.path` advances the AABB over `wait..wait+2` ticks; candidate webs scored by "behind the target" then distance then earliest step.
- *Wiring:* `PreTickEvent` 200; `SaturnClient.TARGETS.report`.
- *Reinterpret:* predictive interception for any moving entity (boat/minecart).

### `TimerModule` â€” global time multiplier
- *Settings:* `Multiplier` 1.0Ã— (0.1Ã—â€“10.0Ã—, stored /10).
- *Mechanism:* `DeltaTrackerTimerMixin` divides vanilla game-time delta by multiplier; `GameTime.nanos()` multiplies elapsed by the same value with remainder accumulation.
- *Note:* `GameTime` still scales while paused; high values destabilise tick-based prediction.
- *Reinterpret:* per-feature time scaling; slow-motion packet debugger.

---

## Player

### `SpinbotModule` â€” silent continuous yaw spin
- *Settings:* `Speed` Step 45/90/180, `Movefix`, `Movefix mode`.
- *Mechanism:* each `tick()` adds speed to `yawOffset`, pins pitch to 90, requests silent rotation priority âˆ’1; `InteractionEvent` 10 / `TargetRefreshEvent` 10 hold local rotation.
- *Note:* `RotationRaycast.interactionRotation` intentionally uses camera rotation while Spinbot owns aim.
- *Reinterpret:* continuous scanner for auto-loot/scanning; sensitivity test harness.

### `OptimizerModule` â€” network/QoS and client-side prediction tweaks
- *Settings:* `Low delay socket`, `Fast player positions`, `Crystals`, `Anchors`, `No eat delay`, `Instant eat finish`, `Ping compensation`.
- *Mechanism:* Netty `TCP_NODELAY`, `IP_TOS=0x10`, `TCP_QUICKACK` on the channel event loop; `SteppedInterpolationHandler` clamps remote-player interpolation to 1; locally removes attacked crystals / charged anchors; eat-finish prediction with `confirmDeadline`.
- *Note:* constants `0x10` and entity event `9` are protocol-specific; tuning is reverted on disable/disconnect.
- *Reinterpret:* standalone QoS toggle; generic client-prediction finalizer.

### `MultiActionsModule` â€” attack while using shield/food
- *Settings:* `Mode` Grim/Custom, `Shield`, `Eat`.
- *Mechanism:* drains queued `keyAttack` clicks; Grim releases use â†’ attack â†’ re-uses; Custom calls `MinecraftAttackInvoker.saturn$attack()` directly.
- *Reinterpret:* generic action interleaver for using+attacking.

### `MiddleClickFriendModule` â€” middle-click a player to toggle friend
- *Settings:* none.
- *Mechanism:* polls SDL middle-button rising edge; `SaturnClient.FRIENDS.toggle(player)`; notification via `DynamicIslandModule.friend(...)`.
- *Note:* uses raw `client.crosshairPickEntity`, not silent rotation.
- *Reinterpret:* middle-click tagging for arbitrary entities.

### `FriendsModule` â€” configurable friend/unfriend key
- *Default:* enabled. *Settings:* `Friend key` (default G), `Mode` Crosshair/Nearest, `Notify`.
- *Mechanism:* edge-triggered action key independent of the module toggle bind. It toggles the crosshair player first and can fall back to the nearest valid player; changes persist through `Friends` in `<gameDir>/Saturn Client/friends.json`. Notifications follow the `DynamicIslandModule.friend(...)` pattern.
- *Wiring:* no direct attack changes; `Targets.attackable(...)`/`TargetFinder.eligible(...)` exclude saved friends globally.
- *Reinterpret:* persistent allowlist editor; crosshair tagging for arbitrary entity categories.

### `FastPlaceModule` â€” shorten the 4-tick right-click delay
- *Settings:* `Delay` 1â€“3 ticks, `Blocks only` true.
- *Mechanism:* `MinecraftFastPlaceMixin` modifies constant `intValue=4` in `startUseItem`.
- *Reinterpret:* universal cooldown clamp; per-item-category place profiles.

### `ClutchModule` â€” place a block under you before fall damage
- *Settings:* `Max damage` 0 hearts, `Raycast`, `BIC` forced 0/0 (priority 9).
- *Mechanism:* `FallPrediction.predict(...,40)`; `unsafe()` for VOID/LIQUID/GROUND; 7Ã—7Ã—5 search around `positionAfter(player,2)`; `BlockPlacement.placeableItem` full-cube blocks.
- *Note:* `maxDamage == 0` uses a 0.6-block drop heuristic; `groundY` refreshes only while grounded.
- *Reinterpret:* fall-save pad with any item; reuse `unsafe()` for auto-elytra deploy.

### `AutoMlgModule` â€” water-bucket save + pickup
- *Settings:* `Max damage` 5 hearts, `Raycast`, `BIC` (priority 10).
- *Mechanism:* descending + `FallPrediction.predict(...,8)` â†’ water aim at landing; forces `shift=true` via `InputEvent` 10; records placed water via `BucketAutoDrainMixin`; picks it back up within 60 ticks after landing.
- *Note:* shift injection can conflict with other input modifiers.
- *Reinterpret:* two-phase placeâ†’pickup state machine for any fluid/collection item.

### `AutoExpModule` â€” repair Mending gear by throwing XP bottles down
- *Settings:* `Durability` 50%, `Switch delay` 1, `Throw delay` 1, `Swap back delay` 2, `RS` (priority âˆ’100).
- *Mechanism:* scans HEAD/CHEST/LEGS/FEET for damaged Mending gear with hysteresis; `SlotSelection` for offhand/hotbar bottle; requires current + server + packet pitch â‰¥ 89.5; throws and restores.
- *Reinterpret:* generic stationary repair/consumable automation.

### `AntiResourcePackModule` â€” spoof or decline resource-pack pushes
- *Settings:* `Mode` Spoof/Decline.
- *Mechanism:* `ClientCommonPacketListenerResourcePackMixin` cancels the push; Spoof sends ACCEPTED â†’ DOWNLOADED â†’ SUCCESSFULLY_LOADED, Decline sends DECLINED.
- *Reinterpret:* per-server pack policy manager; acknowledgement-spoofing template.

---

## Movement

### `OmnisprintModule` â€” sprint in any direction
- *Settings:* `Rotations` true.
- *Mechanism:* `InputEvent` 20 snapshots movement; while moving without shift it returns the same input with `sprint=true`. With `Rotations`, it derives yaw from forward/sideways input (`player.getYRot() + atan2(-sideways, forward)`), requests a silent `Rotation(yaw, current pitch)` at max 180Â°/tick with priority âˆ’2, and applies it immediately; `tick()` keeps re-requesting. `InteractionEvent` 20 holds local rotation during interactions and `TargetRefreshEvent` 20 refreshes `client.hitResult`/`crosshairPickEntity` from the local raycast. `LocalPlayerRotationMixin` relaxes `ClientInput.hasForwardImpulse()` so sprinting is legal sideways/backwards; `RotationRaycast.interactionRotation` treats Omnisprint as local unless a higher-priority aim exists.
- *Wiring:* `alwaysListening()`; active only via `Gameplay.canAct` and when not riding or fall-flying. `allowsAnyDirection(client)` is the passive-mode gate used by the mixin; `usesRotations(client)` is the rotation-ownership gate.
- *Note:* the silent request uses `true` move-fix, so WASD follows the movement yaw rather than the camera yaw.
- *Reinterpret:* reusable movement-direction yaw provider for other rotation consumers; any-direction sprint override without silent aim.

### `SpeedModule` â€” container for three movement modes
- *Settings:* `Mode` Custom/Vanilla/Grim plus all mode settings.
- *Mechanism:* `LivingEntitySpeedMixin` wraps `move(MoverType, Vec3)` for the local player; `Velocity` strips Grim's `extra`; `InputEvent` 40; `InteractionEvent`/`TargetRefreshEvent` 30.
- *Modes:*
  - `VanillaSpeed`: auto-jump while sprinting forward on ground.
  - `CustomSpeed`: `Speed` 8.0 b/s (10â€“300 /10); replaces horizontal velocity with `perTick = speed/10/20`, or `TargetStrafeModule.customMovement(...)`.
  - `GrimSpeed`: `Hop`, `Strafe 45`, `Entity push` (0.199 reach, push-room accounting), `Boats` with latency-aware placement (`spawnTicks = ceil(ping/50)+2`), `Boat leniency` 90%.
- *Note:* `teleported()` always calls `GrimSpeed.teleported()` regardless of mode.
- *Reinterpret:* strategy host for arbitrary movement transformers; prediction hook bus.

### `TargetStrafeModule` â€” orbit the Killaura target
- *Settings:* `Ring` true, `Distance` 2.5 blocks (stored /10), `Optimal speed`, `Invisible`.
- *Mechanism:* `KeyboardInputRotationMixin` TAIL remaps WASD using outward radial velocity correction; tracks 9 target samples + turn rate; `PushOrbitPlanner` predicts Grim push; `Invisible` steers toward the target's head-yaw "behind" point; `TargetStrafeRingRenderer` draws the orbit ring.
- *Reinterpret:* orbit/follow any entity; body-block avoidance.

### `NoSlowModule` â€” remove item-use slowdown
- *Settings:* `Mode` Grim/Custom, `Speed` 100% (Custom).
- *Mechanism:* Grim uses `GrimItemUse` (ping/pong correlation + entity flags) to decide when the server tolerates fast movement, with a landing guard; Custom multiplies `itemUseSpeedMultiplier`. Sprint-while-using is forced in both.
- *Wiring:* `alwaysListening()`; `ConnectionNoSlowMixin`, `LocalPlayerNoSlowMixin`.
- *Reinterpret:* generic server-state confirmation gate; "reverse NoSlow".

### `ElytraBoostModule` â€” faster elytra with fireworks
- *Settings:* `Mode` Grim/Boost, `Speed` 30 b/s displayed, `Hover`.
- *Mechanism:* Boost scales rocket constants `1.5`/`0.1`; Grim fits desired look-driven velocity into per-axis clamps predicted by `glideStep()` and forces packet rotation; rocket owner detection via `FireworkRocketAccessor`.
- *Note:* `toward()` forces at least one sensitivity step so rotation deltas stay nonzero.
- *Reinterpret:* look-driven flight controller for other flight entities; rocket timing optimizer.

### `AutoElyModule` â€” recast elytra on a held jump edge
- *Settings:* none.
- *Mechanism:* `InputEvent` 60 requires current and last-sent input both have `jump`; returns Input with `jump=false` when `canGlideUsing` is true and the player is airborne.
- *Reinterpret:* edge-trigger suppressor for other repeatable actions.

### `ElytraPilotModule`: flies to a place and lands
- Coordinates (`1200 -800`) or a waypoint name. Takes off by itself, keeps its flying height with rockets, goes round mountains, then circles down onto dry, flat ground near the place.
- Refuses to start without open sky, rockets or a healthy elytra. Lands early when the elytra runs low or the rockets are gone. Your movement keys take over.
- In water it floats until you move.

### `NoJumpDelayModule` â€” zero `noJumpDelay`
- *Mechanism:* `LivingEntityNoJumpDelayMixin` HEAD of `aiStep` sets shadowed field to 0 for local player.
- *Reinterpret:* generic field-zeroing framework for vanilla tick delays.

### `NoWebModule` â€” ignore web slowdown
- *Mechanism:* cancels `Entity.makeStuckInBlock` for the local player.
- *Note:* disables block movement slowdowns for the local player, not only cobwebs; this is a mechanical-mismatch change, not a verified server interaction.
- *Reinterpret:* "ignore block movement modifiers" toggle.

---

## Render

### `EspModule` â€” player ESP with 2D/Glow/Box modes
- *Settings:* `Mode` 2D/Glow/Box, `Show self` false, `Invisible players` true, plus per-mode settings (`Box width`, `Box fill`, `Health bar`; `Glow radius`, `Glow intensity`, `Outline width`, `Fill opacity`, `Hurt flash`; `Box opacity`, `Hurt flash`).
- *Wiring:* `OverlayRenderEvent` 20 (2D), `LevelRendererOverlaysMixin` (Box via `CombatLagRenderer.drawBox`), `EntityEspMixin`/`LevelExtractorEspMixin`/`LevelRendererEspMixin` (Glow via outline post chain).
- *Note:* Glow requires `PostProcessingModule.active()`; Box is depth-free.
- *Reinterpret:* per-entity visualizer for loot/projectiles; xray-style outline passes.

### `StorageEspModule`, `BlockEspModule`, `ItemEspModule`, `HoleEspModule`: boxes around things in the world

- *Shared code:* `WorldEspModule` scans a little each tick and hands `WorldBoxes` a list of marks (box, color, optional label); `WorkRenderer` draws them through walls. Range and tracers are shared settings, and Stream Proof hides them.
- *Storage:* chests, barrels, shulker boxes, other containers and spawners with the name of the mob.
- *Block:* any blocks picked on `BlockPickScreen`; starts with diamond ore and ancient debris.
- *Item:* dropped items with name and count, valuable ones in gold.
- *Hole:* one and two wide holes with blast proof floor and walls (green is bedrock, gold is obsidian), optionally dug shafts and tunnels, searched with at most 0.3 ms per tick.

### `BreachSwapModule` and `CartRefillModule`

- *Breach Swap:* holds a Breach mace for the single tick of a sword hit and goes back to the sword.
- *Cart Refill:* refills a hotbar slot that ran out of TNT minecarts or rails from the backpack.

### `TargetEspModule` â€” highlight the current/last target
- *Settings:* `Mode` Ghost/Crosshair/Ring, `Size` 75, `Speed` 10, `Trail length` 25 (Ghost), `Hold time` 1.5 s, `Others` false.
- *Mechanism:* snapshot from `SaturnClient.TARGETS.current()` or crosshair; hold after target loss; `TargetEspRenderer` submits ghost orbit planes, crosshair quad or ring ribbon with hurt flash.
- *Reinterpret:* ability/waypoint lock indicator.

### `NametagsModule` â€” custom entity nametags
- *Settings:* `Players`, `Items`, `Others`, `Shadows`, `Size` 100%.
- *Mechanism:* `OverlayRenderEvent` 30; projects entities, sorts farâ†’near, distance scaling, legacy Â§ colour parsing; suppresses vanilla labels through `EntityRendererNametagsMixin`/`AvatarRendererNametagsMixin`; exposes `drawAt` for trajectory tags.
- *Reinterpret:* waypoint/storage labels; floating info chips.

### `RadarModule` â€” directional arrows to nearby players
- *Settings:* `Radius` 120, `Arrow size` 14, `Range` 128.
- *Mechanism:* `OverlayRenderEvent` 10; ring around screen centre, rotated textured icon, accent colour.
- *Note:* no LOS check; hidden when a screen is open.
- *Reinterpret:* objective compass ring.

### `TrajectoryModule` â€” projectile path + impact time tags
- *Settings:* `Prediction nametag` true.
- *Mechanism:* caches paths by position/velocity/gravity/tick; `ProjectileTrajectory.trace` with `BlockCollisions` + entity hitboxes and `leftOwner`; held-throw prediction from `HeldThrow.find`; resamples 96 points and lerps; `TrajectoryRenderer` draws screen-space-thick lines; tags via `NametagsModule.drawAt`.
- *Reinterpret:* landing marker for utility items; generic ballistic preview.

### `PlaceModule` â€” highlight recently placed blocks
- *Settings:* `Duration` 500 ms.
- *Mechanism:* `MultiPlayerGameModePlaceMixin` snapshots before/after states; changed block â†’ AABB; FIFO max 64; fades via `CombatLagRenderer.drawBox`.
- *Reinterpret:* temporary world markers for breaks/container opens/server ack.

### `BlockHighlightModule` â€” animated glow outline on the targeted block
- *Settings:* `GlowSettings` (fill 0), `Speed` 12.
- *Mechanism:* interpolates shape bounds; emits double-sided quads via `RenderTypes.lightning()` into a mask target; `HandShaderRenderer.renderWorld` applies glow; cancels vanilla outline in game/level renderers.
- *Reinterpret:* placement preview/path-node highlight.

### `HandShadersModule` â€” glow/trail post-processing on hands
- *Settings:* `GlowSettings` (fill 0), `Third person` false, `Trail` false, `Trail fade` 400 ms.
- *Mechanism:* captures held-item render state into a mask target; post chain `hand_shaders` or `hand_trail`; trail uses camera rotation delta â†’ UV shift and fade uniform.
- *Reinterpret:* weapon enchant aura; motion-reactive screen-space trails.

### `AmbienceModule` / `FogModule` / `PostProcessingModule`
- `Ambience`: `Distance` 32, `Thickness` 75%, `Opacity` 85%, `Blur` 60%, `Clouds` 60%, `Darken At Night`; inverse-matrix/world-position uniforms, pastel theme tint, fade after disable.
- `Fog`: `Distance` 64, `Thickness` 75%, `Opacity` 100%, `Tint Sky`, `Darken At Night`; simpler accent fog with `ACCENT_MIX=0.8`.
- Both are configured by `FogPass` and gated by `PostProcessingModule.active()`; disabled in liquids/powder snow/panoramic.
- `PostProcessingModule` is the master gate and is **enabled by default**.
- *Reinterpret:* depth-based colour grading; biome/time warning fog.

### `HandViewModule` â€” held-item scale/offset
- *Settings:* `Size` 100% (50â€“150), `X`/`Y`/`Z` offsets (100 units = 1 block).
- *Mechanism:* `FirstPersonHandViewMixin` after `pushPose`; X mirrors for left hand; pivot `(0,-0.52,-0.72)`.
- *Reinterpret:* per-hand profiles/presets.

### `SwingAnimationsModule` â€” custom first-person swing
- *Settings:* `Mode` Default/Flick/Swipe/Power, `Speed` 100%, `Only swords`, `Only KillAura`.
- *Mechanism:* `LivingEntitySwingSpeedMixin` shortens duration; `FirstPersonSwingAnimationsMixin` replaces/suppresses pose transforms; main hand + `SwingAnimationType.WHACK` only.
- *Reinterpret:* keyframed animation system; use/block animation override.

### `FreecamModule` / `FreelookModule` / `SmoothCameraModule` / `AspectRatioModule`
- `Freecam`: detached camera, `Speed` 10 b/s, `Scroll speed`, `Toggle on damage`, `Toggle on death`; `InputEvent` 1000 zeroes player input; camera mixin sets detached pose.
- `Freelook`: independent look, `alwaysListening()`, mouse priority after Freecam.
- `SmoothCamera`: `Smoothness` 5, exponential position smoothing with reset guards (>16-block jump, perspective change, >0.5 s gap).
- `AspectRatio`: `Ratio` 16:10/4:3/16:9/5:4, overrides projection FOV/culling.
- *Reinterpret:* cinematic camera director; look-divergence debugger.

### `CapeModule` â€” themed/image capes with optional cloth physics
- *Settings:* `Mode` Saturn Client/Hypergamy/Job Application/Bojack, `Physics` false, `Quality` 8 (4â€“32).
- *Mechanism:* `AvatarRendererCapeMixin` rebuilds `PlayerSkin` for the local player; `CapeTexture.clip` animates 44 frames at 50 ms; `CapeCloth` simulates 11Ã—25 Verlet cloth at 1/120 s and emits two-sided extruded geometry; GUI preview via `GuiEntityRendererCapeMixin`.
- *Reinterpret:* skin-provider pipeline for any avatar; adaptive cloth LOD.

### `FakePlayerModule` â€” local damage-testing dummy
- *Settings:* none; fixed entity id `-1337420`.
- *Mechanism:* clones inventory/equipment into `FakePlayerEntity`; cancels attack/interact packets aimed at it; `hit()` reproduces vanilla damage, crits, sweep, knockback, invulnerability and totem revive.
- *Note:* both game-mode and packet hit paths exist; inventory is shared by reference.
- *Reinterpret:* damage log GUI; follow/stationary dummy modes. *(Especially useful in single-player.)*

### `RotationsModule` â€” render silent rotations in third person
- *Settings:* none.
- *Mechanism:* `ModuleManager.afterTick()` captures `packetRotation()`; `LivingEntityRenderRotationMixin` rewrites `bodyRot`/`yRot`/`xRot` in render state; first person skipped.
- *Reinterpret:* client/server rotation divergence overlay.

### `HealthIndicatorsModule` â€” standalone floating health above entities
- *Settings:* `Display` Bar/Number/Both/Hearts, `Players`, `Passive mobs`, `Hostile mobs`, `Other living`, `Self`, `Through walls`, `Override players`, `Damaged only`, `Damaged below`, `After attack`, `Attack time`, `Looking at`, `Look reach`, `Within distance`, `Distance`, `Size`, `Offset`, `Heart size`, `Heart spacing`, `Max hearts`, `Absorption hearts`, `Decimals`, `Status colors`, `Hardcore style`, `Damage trail`, `Attack direction`, `Direction time`. Bar/number-only settings are hidden in Hearts mode where they do not apply.
- *Mechanism:* `OverlayRenderEvent` 30 projects each visible living entity's name-tag attachment through the camera view-projection matrix, depth-scales the result, and draws an SDF bar, optional numeric health, or a crisp 7Ã—6 pixel heart row with half-heart and absorption support through `Renderer2D` and `TextRenderer`. `AttackEvent` records recently attacked UUIDs for `After attack`; `tick()` tracks hurt direction for the optional incoming-damage arrow. `onEnable()`/`onDisable()` clear all caches.
- *Wiring:* independent render module registered after `RotationsModule`; no AutoTrap imports, no trap state, and no shared target requirement. Entity eligibility uses `Targets.bot()`, line of sight, entity category flags and the optional distance/look gates. Friend visibility is unchanged.
- *Credit:* inspired by **Health Indicators by AdyTech99** (Modrinth `health-indicators`, GitHub `AdyTech99/HealthIndicators`), reimplemented here with Saturn Client's renderer, settings and theme colours.
- *Reinterpret:* status-effect badge overlay; damage-direction tutor; per-category HUD filtering presets.

### `TimeModule` â€” client-side time-of-day override
- *Settings:* `Time` 0â€“1435 minutes (default 720, displayed HH:MM).
- *Mechanism:* `ClientClockInstanceMixin` cancels `totalTicks`/`partialTick`; exponential sweep to target and back on disable; wraps the 24000-tick day.
- *Note:* `dayTime()` mutates smoothing state on both getters, so call order matters.
- *Reinterpret:* smooth sky transition controller.

### HUD modules (all `PlacedHudElement`, rendered by `GuiModuleListMixin`)

| Module | Settings | Mechanism / data |
| --- | --- | --- |
| `DynamicIslandModule` | none | Top notification island; `ModuleToggleEvent` 10, `configLoaded/friend/mute` API, delay countdowns from `delayRemaining/delayLimit`; self-enables in `render()`; not draggable. |
| `WatermarkModule` | `FPS`, `Latency`, `Time` | Badge row, 250 ms refresh, `LatencyTracker.onPong`, reorderable badges via RMB drag. |
| `TargetHudModule` | `Hold time` 10 | Target from `SaturnClient.TARGETS` or crosshair; skin head, name, animated health bar with damage trail; `AbstractClientPlayer` only. |
| `EffectsModule` | none | Reads active effects; animated rows, sprite icons, `MobEffectUtil.formatDuration`; cancels vanilla `Hud.extractEffects`. |
| `InventoryHudModule` | none | 3Ã—9 main-inventory grid (slots 9â€“35), item pass after `nextStratum`, `MenuText` decorations. |
| `KeystrokesModule` | none | WASD/mouse buttons from `player.input.keyPresses`; attack/use pulses from `PacketSentEvent`; mouse trail from server rotation delta. |
| `KeybindHudModule` | none | Enabled modules with binds; bind text uppercased. |
| `ModuleListModule` | `Show mode`, `Background`, `Accent bar`, `Border` | Animated array list; `RowShapes` computes joined row corners; wave-coloured accent/border. |
| `SpeedGraphModule` | none | 100-sample ring buffer from `HorizontalSpeed`; docked SDF area/polyline, animated ceiling spring. |
| `BrutalModule` | `Logo size` 45, `Spin speed` 90, `Logo opacity` 35%, `Kill counter` | Rotating logo, red kill flash from `AttackEvent` + death `EntityEventPacket`; `kills` static per session. |

*Common reinterpretation:* all of these are composed from `HudPlacement` + `Renderer2D` + `BlurRenderer.hudGlass` + `HudPopAnimation` + `SpringAnimation` + `ThemeColors`, so new HUD modules can be built by copying one row/panel pattern and swapping the data source.

---

## Client

### `ClickGuiModule`
- *Settings:* `Theme` (Saturn Client/Haunt/Coffee/Sakura/Goon/Candy/Frost), `Menu Style` (`OG Saturn Client` / `Modern Saturn Client`, default Modern), `MenuBackground` (WIP, default false).
- *Bind:* Right Shift. `M` cycles `Menu Style`; `T` cycles `Theme`.
- *Mechanism:* owns the active menu screen plus the legacy `ClickGuiScreen`; handles HUD-editor transitions, `canOpenOver` screen guards, `returnTo` and close/reopen animation state. It is the **only** client-menu opener â€” there is no second FC27 mod or entrypoint.
- *GUI:* Modern style uses `dev.saturnclient.gui.fc27.FcScreen` with all seven categories, filters, search, favorites, selection, live setting edits and a detail panel. OG style uses `dev.saturnclient.gui.screens.OgModernScreen`, a fixed warm brown/gold panel with a category rail, live module list, inline settings pane, search and footer hints. Both read from `ModuleManager.modules()` and live `Setting<?>` objects; `ClickGuiScreen` survives as the embedded HUD-only panel used by `HudEditorScreen`.
- *Keys:* Escape closes (or dismisses an expanded choice), RSHIFT closes, F focuses search, H opens the HUD editor, E toggles the selected module, R restores defaults, V favorites, 4 toggles details, arrows/Tab move through tabs and modules.
- *Note:* module descriptions shown in the detail panel are the real `Module.description()` strings, not the FC27 demo catalog; `catalog.json` was not copied into Saturn Client resources. RSHIFT reopens the GUI rather than closing it from the bind path; `ConfigManager` skips restoring its enabled flag.
- *Reinterpret:* persistent overlay GUI with saved layout; split `MenuBackground` into a standalone menu-skin module.

### `ServerConfigsModule`: a config per server

- Remembers the config you last loaded or saved by hand on a server (`Saturn Client/server-configs.json`) and loads it when you join again. What was set before stays in "Previous setup".
- Joining again with the same config in use changes nothing, so small changes stay. An online config or `Forget this server` clears the entry. Own worlds and LAN worlds are left alone.
- Loading a config never switches this module on or off.

### `MacrosModule`: one key for a chain of actions

- Six macros with a key and a text of steps separated by `;`: `/command`, `wait <ms>`, `on|off|toggle <module>`, `slot <1-9>`, anything else is a chat message.
- One step a tick, 0.3 s between messages, at most 20 steps. The same key again stops a running macro, and so does a world change. Macros are never part of a shared config.

### `StreamProofModule` â€” manual clean-stream cloak
- *Settings:* `Mode` Saturn only/All client visuals, `Hide HUD`, `Hide ESP`, `Hide Notifications`, `Panic key` (default P, rebindable).
- *Mechanism:* the module is a normal configurable module; the panic key enables it immediately and never closes or hides the Saturn GUI. Static gates (`hideHud()`, `hideEsp()`, `hideNotifications()`) are read by the HUD/ESP/notification render paths; `allVisuals()` additionally gates vanilla/third-party HUD hooks in `All client visuals` mode. A targeted `DebugScreenOverlayStreamProofMixin` skips only the debug-overlay `Hud.isHidden()` early return, so the vanilla F3 overlay stays visible without unhiding the rest of the HUD. The ClickGUI is deliberately not gated and has no close handler, so it stays visible and keeps its enabled state while Stream Proof is on. A Minecraft mod cannot hide only from a screen-capture viewer while still drawing to the local window; true viewer-only hiding requires an external overlay or capture exclusion outside this client.
- *Wiring:* the panic key is separate from the module toggle bind and ignores key presses while binding/typing or unfocused. When disabled, every gate returns false.
- *Reinterpret:* presentation-mode profile switcher; per-overlay visibility presets.

### `CinematicMenuModule`
- *Settings:* `Background` Cinematic/Orbit/Vanilla, `Frame pack` Bus Stop/Cinematic, `Target FPS` 60, `Bus events`, `Bus interval min/max` 30/60 s, `Glass opacity` 40%, `Blur radius` 8, `Grain` 3, `Hover glow` 80%, `Hover bloom` 12, `Audio`, `Music` (off), `Loop music`, `Music volume` 70%, `Engine volume` 22%, `Rain volume` 18% (visual streaks only), `Thunder volume` 12%, `Thunder interval` 420 s, `Sky Saturn`, `Server list background`, `Earphone slider`, `Earphone X/Y`, `Reload frames`.
- *Default:* enabled. Music is off by default; `Vanilla` restores the vanilla title screen and `Orbit` uses the original Saturn backdrop.
- *Mechanism:* `FramePack` streams external PNG/JPEG frames from `<gameDir>/Saturn Client/cinematic/<pack>/frames` and optional `bus_frames`; a randomized scheduler fades the bus pass over the ambient loop. `Rain volume` now controls only the drawn streaks; `MenuAudioManager` has no rain oscillator. It synthesizes thunder and the bus engine/door/footstep sounds with Java Sound and, only when `Music` is enabled, decodes an explicit `menu.mp3` or `menu_music.mp3` from the frame pack with bundled JLayer; volumes and the earphone slider are live.
- *Wiring:* `TitleScreenMixin` keeps the real `extractRenderState` call and draws `CinematicMenuRenderer` after the panorama; `TitleVanillaWidgetMixin` visually suppresses only vanilla widgets while third-party menu widgets, icon-only accessibility/language buttons, and the `Mods` button stay live; `ServerListBackgroundMixin` draws only behind `JoinMultiplayerScreen`; `MenuBackdrop` falls back to orbit for the level-loading screen.
- *Assets:* see [`CINEMATIC-MENU.md`](CINEMATIC-MENU.md) and `tools/export-cinematic.ps1`.
- *Reinterpret:* modular cinematic skin host for any full-screen frame sequence and procedural soundscape.

### `HudEditorModule`
- *Settings:* none; `announcesToggle()` false.
- *Mechanism:* immediately disables itself in `onEnable()` and calls `manager.get(ClickGuiModule.class).openHudEditor()` â€” a command-style proxy module.
- *Reinterpret:* general `ActionModule` family for command keybinds.

---

## Menu backdrop

`ClickGuiModule.MenuBackground` â†’ `MenuBackdrop.active()` when `CinematicMenu` is disabled or set to `Vanilla`. `TitleScreenMixin` draws the backdrop after `extractPanorama`, hides the logo/splash fades, and resets on `removed()`. `LevelLoadingScreenMixin` cancels `extractBackground` and draws the same backdrop, resets on `onClose()`. Both mixins are registered in `saturnclient.client.mixins.json`.

When `CinematicMenu` is enabled, `MenuBackdrop` delegates to the cinematic frame pack (or orbit mode) and `TitleScreenMixin` uses the full custom renderer instead. See [`CINEMATIC-MENU.md`](CINEMATIC-MENU.md). `HudEditorScreen.extractBackground()` is untouched; the FC27-derived GUI uses its own `BlurRenderer.backdrop(...)`.

---

## Every registered module

Read from the running client (Saturn 1.3, Minecraft 26.4.1).

### Combat

| Module | Class | What it does |
| --- | --- | --- |
| Aim Bot | `AimbotModule` | Turns you toward the best target, with your angle limits and smoothing. It only aims, you do the clicking. |
| Anchor Aura | `AnchorAuraModule` | Places and detonates respawn anchors near enemies when the charge is ready. |
| Anti Bot | `AntiBotModule` | Stops combat modules from targeting likely server bots. |
| Auto Anchor | `AutoAnchorModule` | Charges and explodes the respawn anchor you are aiming at. |
| Auto Cart | `AutoCartModule` | Places a TNT minecart where your arrow lands or where you aim. |
| Auto Crystal | `AutoCrystalModule` | Places and breaks end crystals on the obsidian or bedrock you are aiming at. |
| Auto GApple | `AutoGAppleModule` | Eats golden apples when health drops below the threshold, without wasting absorption. |
| Auto Mace | `AutoMaceModule` | Times mace strikes and smash attacks against nearby targets. |
| Auto Pot | `AutoPotModule` | Throws a splash healing potion at your feet when your health is low, and buff potions when they run out. |
| Auto Totem | `AutoTotemModule` | Puts a totem in your offhand or a hotbar slot. Inventory mode opens your inventory to do it; Silent and Grim do not. |
| Auto Trap | `AutoTrapModule` | Boxes a target in with obsidian. Can make the obsidian itself from lava and water. |
| Auto Web | `AutoWebModule` | Places cobwebs on nearby players to trap them, on the ground or in the air. |
| Backtrack | `BacktrackModule` | Delays a target's movement so you can still hit where they just were. |
| Bed Macro | `BedMacroModule` | Places beds next to enemies and blows them up. Works where beds explode, such as the Nether and the End. |
| Block Hit | `BlockHitModule` | Raises your shield after each hit, keeps it up for the hold time once it really blocks, then lowers it. |
| Bow Bot | `BowBotModule` | Aims your bow at visible targets and leads their movement, also when they fall or glide. |
| Breach Swap | `BreachSwapModule` | When you hit someone in armor with your sword, swaps to your Breach mace for that one hit. You keep the sword's damage and most of their armor is ignored. |
| Burst Clicker | `BurstClickerModule` | Hits in short bursts with a rest between them. Use Clicker for a steady pace. |
| Cart Aura | `CartAuraModule` | Places a rail and a TNT minecart next to the closest player and shoots it with a flame bow. |
| Cart Refill | `CartRefillModule` | When you use up a TNT minecart or your rails, puts more from your backpack into the same hotbar slot. |
| Clicker | `ClickerModule` | Keeps hitting while you hold attack, each time your weapon is fully charged. Turn off Wait for cooldown for fast clicking on old-combat servers. |
| Combat Debug | `CombatDebugModule` | Draws your reach and nearby hitboxes, for testing. |
| Combat Lab | `CombatLabModule` | Lists what your combat modules are doing right now and what they did last, for testing. |
| Combat Profiles | `CombatProfileModule` | Applies a ready-made set of combat settings, and can put your old ones back. |
| Criticals | `CriticalsModule` | Times small jumps so that your hits land as critical hits. |
| Crossbow Cart | `XbowCartModule` | Places a rail, a TNT minecart and fire, then sets it off with a flaming crossbow shot. |
| Crystal Aura | `CrystalAuraModule` | Places and detonates end crystals near enemies. |
| Dive Mace | `DiveMaceModule` | Combines elytra dives with timed mace smash attacks. |
| Fake Lag | `FakeLagModule` | Holds back packets briefly to simulate latency during fights. |
| Hover Totem | `HoverTotemModule` | Moves the totem under your cursor into the offhand or a chosen hotbar slot. |
| Instant Totem | `TotemFlowModule` | Refills your offhand totem after a pop without opening the inventory. Other items stay in your offhand until your health drops below the limit. |
| Key Pearl | `KeyPearlModule` | Switches to an ender pearl, throws it where you look, then switches back. |
| Key Wind | `KeyWindModule` | Switches to a wind charge, throws it where you look, then switches back. |
| Kill Aura | `KillauraModule` | Attacks nearby players, hostile mobs or animals, whichever you pick, within the range and angle you set. |
| Knockback Delay | `KnockbackDelayModule` | Holds back knockback for a moment so you keep your position. |
| Knockback Displacement | `KnockbackDisplacementModule` | Turns you toward a chosen direction just before a hit so the knockback goes that way, then turns back. |
| Pearl Catch | `PearlCatchModule` | Throws an ender pearl, then a wind charge that catches it. |
| Pearl Grappler | `PearlGrapplerModule` | Throws an ender pearl toward the closest player. |
| Rotation Place | `RotationPlaceModule` | Keeps placing the block you are holding wherever you aim, including where another module aims for you. |
| Safe Anchor | `SafeAnchorModule` | Puts glowstone between you and a respawn anchor before it blows up, so you take less damage. |
| Safe Cart | `SafeCartModule` | Protects you from the blast of your own TNT minecart. |
| Shield Breaker | `ShieldbreakerModule` | Swaps to an axe when you hit a shield, then swaps back. Stun adds one more hit when the shield breaks. |
| Silent Aim | `SilentAimModule` | Sends swings that would miss to the best visible target in range and angle. |
| Spear Mace Double Tap | `SpearMaceModule` | Follows a charged spear hit with a falling mace smash. |
| Spear Swap | `SpearSwapModule` | Swaps to a Lunge spear, stabs, and goes back to the item you were holding. |
| Sprint Reset | `SprintResetModule` | Resets your sprint after each hit so the next one knocks back further. Pick Sprint Tap, W-Tap or S-Tap. |
| Sticky Target | `StickyTargetModule` | Keeps the last valid target selected until a new one takes priority. |
| Stun Cobweb | `StunCobModule` | Places a cobweb at the feet of anyone whose shield just broke, trapping them while they cannot block. |
| Stun Slam | `StunSlamModule` | While you fall onto someone holding up a shield: breaks the shield with your axe, then slams them with your mace. |
| Teams | `TeamsModule` | Spots teammates by name color, tag or scoreboard team, so combat modules leave them alone. |
| Trigger Bot | `TriggerbotModule` | Attacks whoever you look at as soon as your weapon is ready. |
| Velocity | `VelocityModule` | Reduces the knockback you take. Jump Reset times a jump; Custom and Minemen change the motion itself. |

### Bots

| Module | Class | What it does |
| --- | --- | --- |
| Area Miner | `AreaMinerModule` | Mines out an area you pick. Click two corners and it digs layer by layer, picks up what it dropped and eats on its own. |
| Auto Bot | `AutoBotModule` | Picks the unlocked bot that fits your kit and switches mid-fight when the kit changes. |
| Auto Builder | `BuilderModule` | Builds a Litematica schematic for you, block by block. Shows it in the world first, lists the materials and can dig out the space for it. |
| Auto Ore Miner | `OreMinerModule` | Mines the ores you pick and takes safe routes around lava and drops. Repairs its Mending pickaxe and eats when its health gets low. |
| Bot Thoughts | `BotStatusModule` | Shows what the running bot is doing and why. |
| Cart Bot | `CartBotModule` | TNT minecart PvP. Aggressive: cart after cart from up close, and pushes on after every pop. |
| Crystal Bot | `CrystalBotModule` | Crystals and anchors. Defensive: keeps more distance, takes no risky blasts and saves its totems. |
| Diamond SMP | `DiamondSmpBotModule` | Diamond SMP with webs and pearls. Defensive: attacks while ahead and leaves the trade when they could come back. |
| Elytra Mace Bot | `ElytraMaceBotModule` | Elytra mace without rockets. Aggressive: short hops on top of them, one after the other. |
| Farmer | `FarmerModule` | Harvests ripe crops, plants them again and brings the harvest to a chest. Also cuts sugar cane and picks melons and pumpkins, and waits while things grow. |
| Rocket Mace Bot | `RocketMaceBotModule` | Elytra dives with rockets. Aggressive: low, fast dives without a break. |
| SMP Bot | `SmpBotModule` | Survival PvP. Defensive: attacks while ahead and leaves the trade when they could come back. |
| Spear Mace Bot | `SpearMaceBotModule` | Mace smashes from wind charges. Aggressive: launches again and again so they never get to breathe. |
| Storage Sorter | `SorterModule` | Empties your messy chests into the right ones. Looks what is in the chests around, puts each item to its own kind and starts empty chests for the rest. An item frame on a chest works as a label. |
| Sword Bot | `SwordBotModule` | Sword duels. Evasive: in for a hit, then out of their reach until the next one. |
| Tree Chopper | `ChopperModule` | Fells whole trees around you, also tall ones, plants new saplings and brings the wood to a chest. Leaves houses alone. |
| Villager Trader | `TraderModule` | Trades with villagers until it has what you want. Finds the right villager, buys or sells for emeralds and stores the goods in a chest you pick. |

### Player

| Module | Class | What it does |
| --- | --- | --- |
| Anti Crash | `AntiCrashModule` | Blocks data meant to freeze or crash your game: huge chat and titles, particle floods, impossible explosions and entity spam. |
| Anti Resource Pack | `AntiResourcePackModule` | Skips server resource packs: Spoof tells the server they loaded, Decline refuses them. |
| Armor Alert | `ArmorAlertModule` | Warns when armor, your shield or your held tool is close to breaking. |
| Auto Armor | `AutoArmorModule` | Puts on the best armor from your inventory, and can swap out a piece before it breaks. |
| Auto Drain | `AutoDrainModule` | Removes nearby water and lava sources with a bucket, or by filling them with cobwebs. |
| Auto EXP | `AutoExpModule` | Throws experience bottles to repair your armor and the shield in your offhand, then goes back to your item. |
| Auto Eat | `AutoEatModule` | Eats the best food you carry when you get hungry, or a golden apple when you are hurt, then switches back to your item. |
| Auto MLG | `AutoMlgModule` | Places water under you just before a damaging landing, then picks it back up. In the Nether, or without water, it uses powder snow, a cobweb, slime or hay. |
| Auto Reconnect | `AutoReconnectModule` | Rejoins the last server after a disconnect, unless you were banned, are not whitelisted or joined from somewhere else. |
| Auto Respawn | `AutoRespawnModule` | Respawns you after a death and writes down where you died. |
| Auto Tool | `AutoToolModule` | Switches to the fastest hotbar tool for the block you are mining and switches back afterwards. |
| Chat Waypoints | `ChatWaypointsModule` | Turns coordinates people write in chat into waypoints, such as 120 64 -300 or X: 120 Z: -300. |
| Clutch | `ClutchModule` | Places blocks beneath you to save falls before damage is taken. |
| Fake Player | `FakePlayerModule` | Spawns a copy of you that only you can see, for testing combat and visuals. |
| Fast Place | `FastPlaceModule` | Shortens the delay between placing blocks. |
| Friends | `FriendsModule` | Adds or removes the player you are looking at as a friend, with a key or the middle mouse button. |
| Kit Sorter | `KitSorterModule` | Save a layout for each gamemode. When you get a kit, Saturn sees which gamemode it is and puts everything where you like it. |
| Mouse Tweaks | `MouseTweaksModule` | Scroll down on an item to send one across, up to bring one back, with Shift for the whole stack. Hold Shift and drag to quick-move everything you pass. |
| Multi Actions | `MultiActionsModule` | Lets you attack while eating, drinking or blocking with a shield. |
| Nearby List | `PulseModule` | Lists who and what is around you with the distance. Move it in the HUD editor. |
| No Sign Screen | `NoSignScreenModule` | Prevents the sign editing screen from opening. |
| Optimizer | `OptimizerModule` | Cuts delays in the network, player movement, crystals, anchors and eating. |
| Spin Bot | `SpinbotModule` | Spins your character looking down, as others see it, while your own view and movement stay normal. |
| Timer | `TimerModule` | Runs your game faster or slower than normal. 1.0x is the normal speed; servers may pull you back. |
| Visual Range | `VisualRangeModule` | Announces players entering or leaving your render distance, in chat and with a sound. |

### Movement

| Module | Class | What it does |
| --- | --- | --- |
| Auto Elytra | `AutoElyModule` | Hold jump to take off with your elytra, and to open it again whenever you drop out of the glide. It can also put the elytra on when you press jump in the air. |
| Elytra Boost | `ElytraBoostModule` | Makes firework flight with an elytra faster, and can light the next rocket for you when one burns out. |
| Elytra Pilot | `ElytraPilotModule` | Flies to coordinates such as 1200 -800, or to one of your waypoints by name, and lands there. Wear an elytra, keep rockets in your hotbar and start under open sky. |
| Fly | `FlyModule` | Lets you fly: jump goes up, sneak goes down, and you hover when you let go. Servers may pull you back. |
| Inventory Walk | `InventoryWalkModule` | Lets you keep walking while your inventory or a chest is open. Some servers do not allow this. |
| Long Jump | `LongJumpModule` | Multiplies your forward speed when you jump after standing on the ground for the charge time. |
| No Jump Delay | `NoJumpDelayModule` | Removes the delay before jumping again after landing. |
| No Slow | `NoSlowModule` | Keeps you at full speed while you eat, drink or use an item. |
| No Web | `NoWebModule` | Stops cobwebs from slowing you down, while they still save you from falls. |
| Omni Sprint | `OmnisprintModule` | Lets you sprint in any direction, including sideways and backwards. |
| Parkour | `ParkourModule` | Jumps for you at the last moment before a block edge, when there is somewhere to land. |
| Safe Walk | `SafeWalkModule` | Stops you at block edges, as if you were sneaking. |
| Scaffold | `ScaffoldModule` | Places blocks under you as you walk. Aim: Direct uses your own, Rotate turns your view, Conservative turns without moving your view. |
| Speed | `SpeedModule` | Makes you move faster, with modes for different servers. Servers may pull you back. |
| Target Strafe | `TargetStrafeModule` | Circles your Kill Aura target while you hold a movement key. |

### Render

| Module | Class | What it does |
| --- | --- | --- |
| Ambience | `AmbienceModule` | Fills the distance with soft mist and drifting clouds in your theme colors. |
| Anime Sky | `AnimeSkyModule` | Replaces the sky with an anime-style one. Pick a preset, such as JJK, One Piece or Bleach. |
| Anti Blind | `AntiBlindModule` | Removes the blindness, darkness and nausea effects from your screen. |
| Armor HUD | `ArmorHudModule` | Shows your armor, the items in your hands and how much they can still take. |
| Aspect Ratio | `AspectRatioModule` | Stretches the picture to another aspect ratio, such as 4:3. |
| Block ESP | `BlockEspModule` | Shows the blocks you pick through walls, such as ores. |
| Block Highlight | `BlockHighlightModule` | Adds a glowing outline to the block you are looking at. |
| Cape | `CapeModule` | Shows a cape on you that only you see. For My picture, put a PNG named cape.png in the Saturn Client folder. |
| Cooldowns | `CooldownHudModule` | Shows pearls, wind charges, shields and other items that are cooling down, with the seconds left. |
| Coordinates | `CoordinatesHudModule` | Shows where you are, which way you look and the matching place in the other dimension. |
| Crosshair | `CrosshairModule` | Draws a customizable crosshair with color, gap, dot and outline controls. |
| Custom FOV | `CustomFovModule` | Sets a custom field of view while enabled, including wider than the game allows. |
| Damage Popups | `DamagePopupsModule` | Shows floating damage, crit and heal numbers above entities when their health changes. |
| Dynamic Island | `DynamicIslandModule` | Shows Saturn Client notifications and status in a notch at the top of the screen. |
| ESP | `EspModule` | Highlights players, and mobs if you like, through walls as 2D boxes, a glow outline or 3D boxes. |
| Effects HUD | `EffectsModule` | Shows your active potion effects and how long they last. |
| Fight Report | `FightReportModule` | Counts your hits, longest combo, crits, pots and pearls, and shows when you lost the fight. The reset key starts it over. |
| Fog | `FogModule` | Adds fog in your theme color. Ambience is the softer version with clouds. |
| Freecam | `FreecamModule` | Flies the camera around while your character stays put. Servers do not see it. |
| Freelook | `FreelookModule` | Lets you look around without turning your character. |
| Friend Tags | `ClientUsersModule` | Shows a tag above you and your friends. Only you see it, and nothing is sent. |
| Full Bright | `FullBrightModule` | Raises the game's brightness so caves and night are easier to see. |
| Hand Shaders | `HandShadersModule` | Adds a glow, outline and fill to the items in your hands. |
| Hand View | `HandViewModule` | Moves, scales and rotates the items in your hands. |
| Health Indicators | `HealthIndicatorsModule` | Shows floating health bars, hearts and numbers above entities. |
| Hit Effects | `HitEffectsModule` | Adds sparks, slash arcs and shockwave rings to your hits. |
| Hit Sounds | `HitSoundsModule` | Plays a sound of your choice on each hit and another one when your target dies. |
| Hole ESP | `HoleEspModule` | Shows holes where crystals can't hurt you much: green is bedrock, gold is obsidian. Can also show shafts and tunnels dug by players, in pink. |
| Inventory HUD | `InventoryHudModule` | Shows your inventory contents on the HUD. |
| Item ESP | `ItemEspModule` | Shows dropped items through walls. Valuable ones are gold. |
| Jump Circle | `JumpCircleModule` | Draws expanding rings at your feet on jumps and landings. |
| Keybind HUD | `KeybindHudModule` | Lists the keybinds of active modules on the HUD. |
| Keystrokes | `KeystrokesModule` | Displays keyboard and mouse input on the HUD. |
| Kill Counter | `BrutalModule` | Counts your kills since the game started and your streak since your last death, with a flash and a spinning Saturn for each one. |
| Minimap | `MinimapModule` | Shows a small map of the terrain around you with north, players and your waypoints. |
| Module List | `ModuleListModule` | Lists enabled modules on the HUD. |
| Nametags | `NametagsModule` | Replaces name tags with clearer ones that show health, ping, armor, held items and enchantments. |
| Place Highlight | `PlaceModule` | Highlights the blocks you place. |
| Radar | `RadarModule` | Shows arrows around your crosshair that point to nearby players. |
| Rotations | `RotationsModule` | Turns your own model in third person to where the server sees you looking. |
| Shulker Preview | `ShulkerPreviewModule` | Shows what is inside a shulker box when you hover over it. |
| Smooth Camera | `SmoothCameraModule` | Eases the camera towards you so walking, jumps and steps look smoother. |
| Spear Charge Damage | `SpearChargeDamageModule` | Shows how much damage your spear will do while you charge it. |
| Speed Graph | `SpeedGraphModule` | Graphs your movement speed over time. |
| Storage ESP | `StorageEspModule` | Shows chests, shulker boxes, barrels and spawners through walls. |
| Swing Animations | `SwingAnimationsModule` | Changes how your hand swings, and how fast. |
| Target ESP | `TargetEspModule` | Highlights your current target through walls. |
| Target HUD | `TargetHudModule` | Shows your current target's health and status on the HUD. |
| Time Changer | `TimeModule` | Sets the time of day that you see. |
| Totem Pop Chams | `TotemPopChamsModule` | Shows a rising ghost and a shockwave ring when a player pops a totem. |
| Trails | `TrailsModule` | Draws fading motion trails behind players. |
| Trajectories | `TrajectoryModule` | Shows where your arrows, pearls and other projectiles will fly and land. |
| Vignette | `VignetteModule` | Darkens the screen edges, with a pulse at low health and a flash when you are hurt. |
| Watermark | `WatermarkModule` | Shows FPS, ping, and time in a HUD overlay. Right-drag a badge in chat to reorder them. |
| Waypoints | `WaypointsModule` | Marks spots with a box, name and distance. Hold the create key to mark several blocks, or sneak with it to delete. You can also type a name and place below. |
| Weather Changer | `WeatherModule` | Shows clear sky, rain or a thunderstorm, whatever the server's weather is. |
| Wet Floor | `WetFloorModule` | Makes ground surfaces look wet with subtle reflections. |
| Zoom | `ZoomModule` | Smoothly zooms the camera while the zoom bind is held. Scroll to zoom further in or out. |

### Client

| Module | Class | What it does |
| --- | --- | --- |
| Cinematic Menu | `CinematicMenuModule` | Replaces the title screen with the animated Saturn scene, with optional sounds and music. |
| Click GUI | `ClickGuiModule` | Opens this menu, where you find, change and switch modules. |
| Cycle Theme | `CycleThemeModule` | Switches to the next Saturn Client theme each time you press its bind. |
| Discord RPC | `DiscordRpcModule` | Shows Saturn Client on your Discord profile. Needs an Application ID from discord.com/developers. |
| HUD Editor | `HudEditorModule` | Opens the editor for moving, resizing and switching HUD elements. |
| Macros | `MacrosModule` | One key runs a chain of actions, separated by ; such as: /kit sword; wait 500; on Kill Aura; slot 1. You can use /command, wait, on, off, toggle, slot or a chat message. |
| Post Processing | `PostProcessingModule` | Adds blur and fades to the HUD and menus. Turning it off also hides Anime Sky, Fog and Ambience. |
| Server Configs | `ServerConfigsModule` | Loads the config you last used on a server when you join it again. Load or save a config while you play there to set it. |
| Star Catcher | `StarCatcherModule` | Click the shooting stars on the title screen to earn points and unlock the bots. Long streaks multiply your points. |
| Stream Proof | `StreamProofModule` | Hides the HUD, ESP and notifications while you stream. The menu itself is never hidden. |
