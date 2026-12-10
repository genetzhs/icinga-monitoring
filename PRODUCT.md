# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users
A single owner (personal use) who runs their own Icinga 2 masters and checks the app a few times a day, or opens it from an alert notification.

## Product Purpose
Native Android client for Icinga 2: polls one or more masters over the REST API, shows current problems, and raises notifications only for new HARD problems with anti-flap control. Success: a real outage is noticed fast and nothing else wakes the owner.

## Positioning
No backend: the phone talks to the masters directly (TLS pinning, encrypted credentials), with noise control (HARD-only, min duration, confirmation polls, quiet hours, per-problem mute).

## Constraints
- Implemented in Jetpack Compose / Material 3; mockups must translate 1:1 to Compose.
- Visual reference chosen by the owner: a dark neumorphic smart-home UI (Pinterest pin 322500023327222311) — follow it closely.
