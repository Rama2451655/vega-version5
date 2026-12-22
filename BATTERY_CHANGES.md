# Battery changes (no UI / feature changes)

1. Wake-word mic loop (VegaVoiceForegroundService.captureLoop): mic chunks 40 ms -> 80 ms (100 ms in Super Saver).
   Same audio and the same model, half the CPU wake-ups. Silence gate, zero-audio detection and noise-floor
   smoothing are now time-based so they behave exactly as before. Mic buffer raised to 400 ms so it cannot overrun.
2. Watchdog: runs every 10 s while healthy (5 s only while paused / recovering) instead of always 5 s.
3. SoundEnhancer.refreshIfChanged: returns immediately when no player has an effect chain attached,
   skipping audio-route and media-session queries every tick.
4. Device-tilt accelerometer (rememberDeviceTilt): registered only while the app is resumed on screen,
   no longer left running when the app is in the background.

Not changed on purpose: wake-word accuracy settings, the always-on foreground service, the accessibility config, all visuals.

# Sound change: Flagship preset
New SoundEnhancer.Preset.FLAGSHIP (now the default): boAt tight punchy bass + JBL energy/forward voice + Sony clean detail and air.
10-band curve (40 Hz to 12 kHz): 4.5, 5.5, 3.5, -1.5, -0.5, 1, 1.5, 2, 2.5, 2 dB. Voice: "flagship sound", "premium sound", "next level sound".
Uses the existing limiter, 3D virtualizer, beat level and speaker/earbud adaptation, so it stays loud but smooth. UI is unchanged.

# Round 2 (deeper pass)
5. SuperSaver.effective(): the always-listening loop now also uses the saver settings when Android Battery Saver is on,
   or the battery is 15% or lower and not charging (wake word still works; fewer CPU wake-ups, more quiet noise skipped).
6. GeminiEdgeGlow: the full-screen overlay glow no longer runs its endless animations while idle and faded out.
7. SoundEnhancer: the phone's old 5-band equaliser is switched off when the 10-band one in the limiter does the shaping
   (a flat equaliser still cost CPU on every audio buffer while music played).
Checked and already fine (not changed): no polling loops in the ViewModel, timers sleep until due, nudges are one
non-waking alarm, wake locks are 3-4 s, recognizer retries are bounded, accessibility listens to window changes only.
