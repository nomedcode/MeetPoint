# MeetPoint — Native Android Design System (`design.md`)

> Single source of truth for MeetPoint's native Android (Kotlin + Jetpack Compose) UI, tokens, Mapbox Standard basemap, and Empty & Error States.

---

## Overview

MeetPoint is a group meeting-point optimization app for native Android (Kotlin + Jetpack Compose) that helps friends find the fairest place to meet based on everyone's starting location, travel mode, and estimated travel time.

Its visual language evolves directly from the Wannathis Taxi App UI Kit: a bright, uncluttered cool-gray vector map paired with crisp white bottom sheets, electric royal blue primary actions, and restrained typographic hierarchy.

- **Design Style:** Modern Utility Minimalism with Material 3 accessibility discipline.
- **Theme Polarity:** Light-first (matching the daytime map-first reference), with full dark-mode token support.
- **Localization:** Designed for both English and Indonesian copy.

---

## Colors

```yaml
colors:
  route-purple: "#7B3FE4"
  route-green: "#0E8A5D"
  route-orange: "#D9531E"
  route-ochre: "#9C6B00"
  map-water: "#C8CFD6"
  map-land: "#F2F4F7"
  map-park: "#E6ECE8"
  map-road: "#FFFFFF"
  light:
    primary: "#003DCC"
    on-primary: "#FFFFFF"
    primary-container: "#1052FF"
    on-primary-container: "#E1E4FF"
    secondary: "#4659A8"
    on-secondary: "#FFFFFF"
    secondary-container: "#96A9FE"
    on-secondary-container: "#263B89"
    error: "#BA1A1A"
    on-error: "#FFFFFF"
    error-container: "#FFDAD6"
    on-error-container: "#93000A"
    background: "#FBF8FF"
    on-background: "#191B25"
    surface: "#FBF8FF"
    surface-container-lowest: "#FFFFFF"
    surface-container-low: "#F3F2FF"
    surface-container: "#EDEDFB"
    surface-container-high: "#E7E7F5"
    surface-container-highest: "#E1E1EF"
    on-surface: "#191B25"
    on-surface-variant: "#434656"
    outline: "#737688"
    outline-variant: "#C3C5D9"
  dark:
    primary: "#B8C4FF"
    on-primary: "#002585"
    primary-container: "#1052FF"
    on-primary-container: "#E1E4FF"
    error: "#FFB4AB"
    on-error: "#690005"
    error-container: "#93000A"
    on-error-container: "#FFDAD6"
    background: "#11131C"
    on-background: "#E1E1EF"
    surface: "#11131C"
    surface-container-lowest: "#0C0E17"
    surface-container-low: "#191B25"
    surface-container: "#1D1F29"
    surface-container-high: "#282934"
    surface-container-highest: "#33343F"
    on-surface: "#E1E1EF"
    on-surface-variant: "#C3C5D9"
    outline: "#8D90A2"
    outline-variant: "#434656"
```

---

## Typography

- **Headline:** `Red Hat Text` (Weights `500`, `600`, `700`)
- **Body / Label:** `Radio Canada Big` (Weights `400`, `500`, `600`, `700`)
- **Monospace:** `Source Code Pro` (Weight `500`)

| Token | Font | Size | Weight | Line Height |
| :--- | :--- | :--- | :--- | :--- |
| `display-sm` | Red Hat Text | 28px | 700 | 34px |
| `headline-lg` | Red Hat Text | 24px | 700 | 30px |
| `headline-md` | Red Hat Text | 20px | 600 | 26px |
| `title-lg` | Red Hat Text | 18px | 600 | 24px |
| `title-md` | Radio Canada Big | 16px | 600 | 22px |
| `body-lg` | Radio Canada Big | 15px | 400 | 22px |
| `body-md` | Radio Canada Big | 14px | 400 | 20px |
| `body-sm` | Radio Canada Big | 12px | 400 | 16px |
| `label-lg` | Radio Canada Big | 15px | 600 | 20px |
| `label-md` | Radio Canada Big | 13px | 500 | 18px |
| `label-sm` | Radio Canada Big | 12px | 600 | 16px |
| `mono-sm` | Source Code Pro | 12px | 500 | 16px |

---

## Spacing & Shapes

- **Spacing Scale:** `4px` (`xs`), `8px` (`sm`), `12px` (`md`), `16px` (`lg`), `20px` (`xl`), `24px` (`2xl`), `32px` (`3xl`).
- **Corner Radii:** `4px` (`sm` attribution), `8px` (`DEFAULT` chips/segments), `12px` (`md` buttons, inputs, cards, error banners), `24px` (`xl` bottom-sheet top corners), `9999px` (`full` icon wells & circular map controls).

---

## Empty & Error States Specification

Applies directly to the **Empty & Error States** screen:

1. **Inline Network / Routing Error Banner:**
   - Surface: `error-container` (`#FFDAD6`) with `1px` `error` (`#BA1A1A`) border and `12px` (`md`) radius.
   - Foreground: `on-error-container` (`#93000A`) for both leading `error` icon, message (`body-sm`), and `Retry` action (`label-md`, `min-h-[36px]`).
   - Semantics: `role="alert"` (`LiveRegionMode.Polite` in Jetpack Compose).
2. **Empty Friends Container:**
   - Surface: `surface-container-low` with `1px` `outline-variant` border and `12px` (`md`) radius—no decorative illustrations.
   - Leading `40px` circular icon well (`surface-container-lowest` + `group_add` icon).
   - Clear title (`No friends added yet`) + concise guidance (`Add at least 2 friends with their starting points and travel modes to compare venues.`).
3. **Action Hierarchy (Empty State):**
   - Primary CTA: `Add a friend` (`bg-light-primary-container`, `text-light-on-primary`, `min-h-[48px]`).
   - Disabled Secondary/Dependent CTA: `Compare venues` (`bg-light-surface-container-high`, `text-light-on-surface-variant`, `min-h-[48px]`, >= 4.5:1 contrast).

---

## Native Android & Mapbox Standard Rules

- **Safe Areas:** `WindowInsets.safeDrawing` on `Scaffold` + `navigationBarsPadding()` on bottom-sheet footers.
- **Keyboard & Scroll:** `imePadding()` + `verticalScroll` on form sheets (`AddFriend`) and venue comparison lists (`CompareVenues`).
- **Touch Targets:** Minimum `48.dp` (`min-h-[48px]`) on all buttons, list rows, and map controls.
- **Mapbox Standard:** Minimal Light basemap with subtle 3D extruded buildings (`#E4E7EC` / `#D7DBE2`), `Mapbox · OpenStreetMap` attribution, and distinct route/pin/search-boundary layers.
