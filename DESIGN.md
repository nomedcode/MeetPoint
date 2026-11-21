# MeetPoint design direction

The layout reference is the [Wannathis Taxi App UI Kit](https://taxi-kit.wannathis.one/preview),
named in `docs/spec.md` §4. MeetPoint uses its map-and-panel structure. It does not copy the
kit's taxi content (cars, prices, payment cards). The colors below were sampled from the kit's
preview images on 2026-11-20.

Design read: a mobile map utility for groups of friends in Bandung and Jabodetabek, in the
kit's map-and-panel language. Dial: ENERGY 1 / RHYTHM 1 / MOTION 1.

- ENERGY 1: people open the app to settle a plan quickly, so the map and the times are the
  product and the chrome stays quiet.
- RHYTHM 1: every screen uses the same map-plus-panel frame on purpose, so a user learns one
  layout and every screen keeps the map in the same place.
- MOTION 1: only the platform's own state feedback (ripples, button states). Nothing loops.

## Structure

- Every screen is a map with one white panel over it. The panel has 24dp top corners and is the
  only surface with a large shadow, because it is the one layer that lifts above the map.
- Home and Friends show a large map with the panel sized to its content. Add a Friend gives the
  form most of the height. Compare Venues starts with a full-screen map and a short bar showing the
  winner and the Show venues action.
- Controls that sit on the map (the back button, the Friends area card) are white surfaces with
  a small shadow, so they stay readable over any map tile.
- The Results map puts the Visualize search button at the upper right, beside Back. It is a white
  map control with one fixed size and label; preparing and failure messages appear in a separate
  note below it, above attribution and the venue panel. There is no color legend: each friend's
  name sits above their start dot in theme text with a halo.
- On screens with a primary action, its full-width button is pinned to the bottom of the panel,
  so it stays reachable while the panel content scrolls.
- On Results, tap the bar or drag it upward to expand it. Tap Hide venues or drag the header down
  to collapse it.
- Venue cards stay a vertical list rather than the kit's sideways cards. A card holds one ETA per
  friend (up to 6), which does not fit a narrow card, and the spec orders cards by the engine's
  ranking from top to bottom.

## Color

| Role | Light | Dark | Reason |
|---|---|---|---|
| Primary (the accent) | `#1251FE` | `#A8BFFF` | The kit's blue marks primary and text actions, pins, focus, selection and progress. |
| Text | `#404958` | `#E3E7EC` | The kit's slate heading color, softer than black on white. |
| Secondary text | `#5F6B7A` | `#A9B2BE` | Passes 4.5:1 on both the surface and the card fill. |
| Surface | `#FFFFFF` | `#121418` | The kit's white panels. |
| Card fill | `#F7F8FA` | `#1E2228` | The kit's secondary container. |
| Pin badge fill | `#E9EDF0` | `#2C323A` | The grey circle behind the pin on area, place and friend rows. |
| Error | `#C62828` | `#FFB4AB` | Warnings and notices. |

Two core colors (blue and slate) plus neutrals and the error red. The kit has no dark theme. The
app follows the system setting, and the dark scheme keeps the same roles. The map style follows
it too: OpenFreeMap `positron` in light mode and `dark` in dark mode. The greyscale tiles keep the
blue winner and the color-matched friend dots and routes visible.

## Type

The system sans (Roboto). The kit uses a plain system sans, it renders English and Indonesian
well at small sizes, and it costs no font download. The venue name leads the winner bar and each
venue card. The street, when available, sits directly below it in secondary text.

## Shape and spacing

- 24dp corners on the panel, 16dp on cards, fields and buttons, 8dp on small labels. Buttons are
  not pills, so they read as buttons rather than tags.
- 20dp side margins inside the panel, 12dp between items, 56dp-tall primary buttons and 48dp
  minimum touch targets. When a landscape keyboard leaves little room, Save friend drops to 48dp
  so the focused field stays whole above it.

## Motif

The blue pin with a soft halo marks "where someone starts" and "where everyone meets". It appears
on the map (start and winner), in the launcher icon (a white pin on the kit blue), and as the
grey pin badge on area and place rows.

## Icons

Material icons (filled), drawn as vector drawables. They match Android's own controls and the
kit's filled glyphs. Each one maps to an action or a place: back, search, current location,
pin, remove and the dropdown arrow. Material icons are Apache 2.0.
