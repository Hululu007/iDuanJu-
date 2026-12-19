---
version: 1.0
name: Slate Marquee (iDuanJu Edition)
base_style: slate-marquee (stringers.io/styles/cards/slate-marquee.md)
description: "A dense, catalog-first cross-platform streaming & reading design system: cool slate-charcoal canvas (#14181C), near-black chrome band (#0B0E11) with centered wordmark and 4-segment pill bar, crisp 3-column 4px-radius cover walls, hairline-separated rows — and iDuanJu Acid Lime (#C8F542 / Olive #4F6B00) as the unified primary brand accent."
colors:
  primary: "#C8F542"
  light:
    chrome: "#F6F8FA"
    canvas: "#FFFFFF"
    surface: "#EEF1F4"
    elevated: "#E4E9EE"
    pill: "#C9D3DD"
    hairline: "#DDE3E9"
    tab-bar: "#F0F3F6"
    ink: "#14181C"
    text: "#2C3440"
    secondary: "#556677"
    tertiary: "#738496"
    accent: "#4F6B00"
    on-accent: "#FFFFFF"
    accent-soft: "#1C4F6B00"
    accent-line: "#5C4F6B00"
    rating: "#4F6B00"
    selected-glyph: "#4F6B00"
    badge: "#D58514"
    danger: "#D93A3A"
    favorite: "#E03E82"
  dark:
    chrome: "#0B0E11"
    canvas: "#14181C"
    surface: "#1C2228"
    elevated: "#242C35"
    pill: "#445566"
    hairline: "#2C3440"
    tab-bar: "#101418"
    ink: "#FFFFFF"
    text: "#D8E0E8"
    secondary: "#99AABB"
    tertiary: "#6D8399"
    accent: "#C8F542"
    on-accent: "#0B0E11"
    accent-soft: "#24C8F542"
    accent-line: "#70C8F542"
    rating: "#C8F542"
    selected-glyph: "#C8F542"
    badge: "#F2B55C"
    danger: "#FF6B6B"
    favorite: "#FF5FA8"
typography:
  wordmark: { fontFamily: "SF Pro / Noto Sans SC", fontSize: 22px, fontWeight: 800, lineHeight: 1.0, letterSpacing: -0.4px }
  reading-title: { fontFamily: "SF Pro / Noto Sans SC", fontSize: 26px, fontWeight: 700, lineHeight: 1.15, letterSpacing: -0.3px }
  stat-figure: { fontFamily: "SF Pro / JetBrains Mono", fontSize: 22px, fontWeight: 700, lineHeight: 1.0 }
  section-head: { fontFamily: "SF Pro / Noto Sans SC", fontSize: 19px, fontWeight: 700, lineHeight: 1.2 }
  shelf-title: { fontFamily: "SF Pro / Noto Sans SC", fontSize: 16px, fontWeight: 700, lineHeight: 1.25 }
  item-title: { fontFamily: "SF Pro / Noto Sans SC", fontSize: 14px, fontWeight: 600, lineHeight: 1.25 }
  body: { fontFamily: "SF Pro / Noto Sans SC", fontSize: 14.5px, fontWeight: 400, lineHeight: 1.5 }
  segment: { fontFamily: "SF Pro / Noto Sans SC", fontSize: 13.5px, fontWeight: 600, lineHeight: 1.0 }
  eyebrow: { fontFamily: "SF Pro / JetBrains Mono", fontSize: 11.5px, fontWeight: 600, lineHeight: 1.2, letterSpacing: 1.2px }
  meta: { fontFamily: "SF Pro / Noto Sans SC", fontSize: 12px, fontWeight: 500, lineHeight: 1.2 }
rounded:
  cover: 4px
  cover-thumb: 3px
  meta-pill: 6px
  segment-pill: 7px
  segment-track: 10px
  sheet: 18px
  full: 9999px
spacing:
  margin: 16px
  grid-inset: 14px
  grid-gap: 10px
  row-pad: 14px
  section-pad: 18px
  segment-height: 36px
---

## Project overrides

Based on Stringers' **Slate Marquee** (`slate-marquee`), adapted specifically for **iDuanJu (i短剧)** cross-platform media aggregation (iOS SwiftUI, Android Jetpack Compose + Android TV, Desktop Flutter + Rust):

1. **Brand accent kept as iDuanJu Acid Lime (`#C8F542` dark / `#4F6B00` light)** instead of Slate Marquee's emerald `#00E054` and sky-blue `#40BCF4` tab glyph.
   - `accent` is used **only** for: primary playback CTA capsule (with `#0B0E11` dark ink), active tab glyph/indicator, TV focus ring (`2dp`), playback progress bar, and rating pips.
   - Never use `accent` for full card backgrounds, large headers, or body text.
2. **Doodle / dashed-rim reduction**:
   - Remove dashed/sketch borders and nested card boxes from normal poster grids, music rows, and settings lists.
   - Reserve hand-drawn/doodle marks strictly for empty-state illustrations, onboarding callouts, and the app mark.
3. **Scoped Liquid Glass (performance & craft balance)**:
   - Content surfaces (`canvas`, poster grids, hairline lists) stay **100% flat** with zero blur.
   - Glass/frosted material is reserved strictly for floating chrome: detail-page back/more circular buttons (`40pt`), floating mini music bar, player control capsules, and bottom sheets (iOS 26+ uses native `.glassEffect`; Android/Desktop use lightweight translucent tint without expensive stacked blurs).
4. **Unified Music Module**:
   - Music screens (including Android's `CodaMusicDesign.kt`) must consume the shared `IdjColors` / `STVTheme` / `IdjTheme` tokens above instead of maintaining a separate palette.
5. **Cross-platform navigation & Android TV**:
   - **Phone**: flat bottom tab bar (`tab-bar` slab + `1px` top `hairline`), max 4 primary tabs; content switches via the top 4-segment pill bar (`#1C2228` track, `#445566` active capsule) so vertical space stays open.
   - **iPad / Foldable / Desktop**: left Navigation Rail (`chrome` `#0B0E11` + `1px` right `hairline`), multi-column responsive cover grid.
   - **Android TV**: pure flat `#0B0E11` canvas, no blur, `2dp` `#C8F542` focus ring + `1.06x` scale on the focused poster card for 3-meter legibility.
6. **Semantic status colors**:
   - `favorite`: `#FF5FA8` (dark) / `#E03E82` (light) for favorited hearts.
   - `danger`: `#FF6B6B` (dark) / `#D93A3A` (light) for LIVE dot, destructive actions, and errors.
   - `badge`: `#F2B55C` (dark) / `#D58514` (light) for unread update dot or episode update badge.

---

# Design System: Slate Marquee (iDuanJu Edition)

## 1. Visual Theme & Atmosphere

A lit cinema marquee over a cool slate-charcoal room. The canvas is cool slate (`#14181C` dark / `#FFFFFF` light) — never pure black `#000000`. Above it sits a tighter, darker **chrome band** (`#0B0E11` dark / `#F6F8FA` light) closed by a crisp `1px` hairline (`#2C3440` dark / `#DDE3E9` light).

**Let posters carry the color.** Short-drama, movie, comic, novel, and album covers are rich and saturated — surrounding chrome stays neutral slate-grey so nothing competes with the artwork.

## 2. Cross-Platform Token Mapping

| Token Role | Dark | Light | Android (`Theme.kt`) | iOS (`Theme.swift`) | Desktop (`idj_theme.dart`) |
|---|---|---|---|---|---|
| Chrome | `#0B0E11` | `#F6F8FA` | `IdjColors.pin` / new `chrome` | `STVTheme.chrome` | `IdjTheme.chrome` |
| Canvas | `#14181C` | `#FFFFFF` | `IdjColors.bg` | `STVTheme.bg` | `IdjTheme.bg` |
| Surface | `#1C2228` | `#EEF1F4` | `IdjColors.surface` | `STVTheme.surface` | `IdjTheme.surface` |
| Elevated | `#242C35` | `#E4E9EE` | `IdjColors.elevated` | `STVTheme.elevated` | `IdjTheme.elevated` |
| Pill (active seg) | `#445566` | `#C9D3DD` | new `IdjColors.pill` | `STVTheme.pill` | `IdjTheme.pill` |
| Hairline | `#2C3440` | `#DDE3E9` | `IdjColors.hairline` | `STVTheme.hairline` | `IdjTheme.hairline` |
| Tab bar | `#101418` | `#F0F3F6` | `IdjColors.bar` | `STVTheme.bar` | `IdjTheme.bar` |
| Text (primary) | `#D8E0E8` | `#2C3440` | `IdjColors.text` | `STVTheme.text` | `IdjTheme.text` |
| Ink (display) | `#FFFFFF` | `#14181C` | `IdjColors.ink` | `STVTheme.ink` | `IdjTheme.ink` |
| Secondary (steel) | `#99AABB` | `#556677` | `IdjColors.secondary` | `STVTheme.secondary` | `IdjTheme.secondary` |
| Tertiary | `#6D8399` | `#738496` | `IdjColors.tertiary` | `STVTheme.tertiary` | `IdjTheme.tertiary` |
| Accent (Acid Lime) | `#C8F542` | `#4F6B00` | `IdjColors.accent` | `STVTheme.accent` | `IdjTheme.accent` |
| On Accent | `#0B0E11` | `#FFFFFF` | `IdjColors.onAccent` | `STVTheme.onAccent` | `IdjTheme.onAccent` |
| Favorite | `#FF5FA8` | `#E03E82` | `IdjColors.favorite` | `STVTheme.favorite` | `IdjTheme.favorite` |
| Danger / LIVE | `#FF6B6B` | `#D93A3A` | `IdjColors.danger` | `STVTheme.danger` | `IdjTheme.danger` |
| Badge / Warm | `#F2B55C` | `#D58514` | `IdjColors.accentWarm` | `STVTheme.accentWarm` | `IdjTheme.accentWarm` |

## 3. Component Rules

- **Segment pill bar**: `36pt` track height, `Surface` fill, `10pt` radius; active segment is `Pill` (`#445566` / `#C9D3DD`) with `7pt` radius inset `3pt`; `1pt × 16pt` `Hairline` dividers between inactive segments.
- **Poster cover (Short drama / Video / Comic / Novel)**: `2:3` or `3:4` aspect, **`4pt` continuous radius**, `0.75pt` `white @ 12%` inner rim (dark mode) or `black @ 8%` (light mode). Grid: `3` columns on phone, `14pt` horizontal inset, `10pt` gutters. Single optional badge pill (`6pt` radius) in top-right corner.
- **Landscape cover (Live / TVBox / Video)**: `16:9` aspect, `6pt` radius, subtle bottom scrim with title & `LIVE` dot (`danger`).
- **Shelf strip (Collections / Music playlists)**: 5–6 covers butted together inside a single `4pt`-radius rim, title + count above, one-line steel description below.
- **Hairline rows (History / Rankings / Music tracks / Search results)**: `14pt` vertical padding, `1pt` `Hairline` inset `16pt` from leading edge. Zero card wrappers, zero outer borders.
- **Detail page**: `~340pt` blurred cover-art backdrop fading smoothly into `Canvas`; title + metadata + `Acid Lime` primary play capsule on the left, floating `4pt`-radius cover card (only element with shadow: `black @ 50%, r14, y8`) on the right. Episode grid uses flat `Surface` chips with `Acid Lime` border/fill for the active episode.
- **Glass controls**: strictly `40pt` circular back/more buttons on detail backdrops, floating mini-player bar, and modal sheets.

## 4. Do's and Don'ts

- **Do** separate rows and sections with `1pt` hairlines instead of nested rounded cards.
- **Do** keep cover corners sharp (`4pt` / `3pt` thumbs) so artwork reads like a curated cinema catalog.
- **Do** reserve `#C8F542` (Acid Lime) for active indicators, focus rings, progress bars, and the primary Play CTA.
- **Don't** put white text on `#C8F542` (always use `#0B0E11` dark ink for high contrast).
- **Don't** re-introduce dashed/hand-drawn borders on list rows or poster cards.
- **Don't** apply heavy full-screen blur layers over scrolling Android lists.
- **Don't** fork a separate color palette inside the Music, Novel, or Comic modules.

## 5. Phased Implementation Plan (Zero Upstream Breakage)

1. **Phase 1 — Tokens (low risk)**: Update `android/.../ui/theme/Theme.kt`, `STV/Views/Theme.swift`, and `desktop/lib/theme/idj_theme.dart` to the Slate Marquee + Acid Lime palette above; unify `CodaMusicDesign.kt` onto `IdjColors`.
2. **Phase 2 — Chrome & Flat Components**: Replace dashed/nested card wrappers with `4pt` covers + `1pt` hairlines, introduce the shared `36pt` 4-segment pill bar, and scope blur/glass strictly to floating overlays.
3. **Phase 3 — Detail & Adaptive Shells**: Align Detail backdrop + floating right-side cover card + episode grid; tighten Android TV `2dp` `#C8F542` focus ring and Desktop/iPad Navigation Rail.
