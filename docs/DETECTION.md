# Anticheat detection heuristics — reference for Saturn modules

Distilled from the AGC (AntiGamingChair) server anticheat source (checks `AimAssistA-D`,
`AutoClickerA-G`, `BadPacketsA-D`, rotation/packet checks) and the ABCurves detection study.
No bypass is guaranteed; this documents the *signals* anticheats watch so module behavior
stays inside human ranges.

## Aim/rotation

| Check class | Signal | Saturn mitigation |
|---|---|---|
| AimAssistA | Same **whole-degree** yaw delta repeated within 10s of an attack | Humanize: per-tick random deltas, speed variance |
| AimAssistB | Same **one-decimal** yaw delta repeated (non-whole) | Same — deltas are randomized continuously |
| AimAssistC | Yaw rotates ≥3° while pitch stays **exactly equal** (x5 VL) | Aim jitter perturbs pitch too (±50% of yaw jitter) |
| AimAssistD | Average rotation speed differs between cursor-over-entity and not | Bell-shaped gesture speed varies with distance regardless of hit status |
| Rotation/GCD checks | Rotations not consistent with the client's mouse sensitivity grid | Silent rotations snap to sensitivity (`RotationUtils.snapToSensitivity`) |
| BadPackets | Impossible pitch (±>90), NaN/inf, out-of-order packets, duplicate rotation packets | Pitch clamped; packet order managed by the rotation manager |

## Attacks / packets

- **Same-tick slot change + attack** is a classic flag (post/order checks). Modules now
  enforce ≥1 tick between carried-item change and the attack packet (SpearMace humanize).
- Attacks while attack charge is far below full are watched (no-cooldown heuristics).
- Identical inter-attack intervals are flagged (autoclicker checks A-G measure interval
  distribution, std deviation, and CPS caps) — click/timing modules should keep humanized
  interval variance, never constant delay.

## Movement texture (ABCurves detection study)

- Statistical judges compare **speed/turn distributions, jerk, entropy**, and 1 kHz report
  texture; cold detectors (no reference) caught 0/1280 generated trials on those signals.
- Practical rule: avoid constant values anywhere (delays, rotation steps, intervals), and
  never move in perfectly straight rotation lines.
