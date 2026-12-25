---
name: Bank of Mars
description: A quiet, calibrated slate monograph where real elapsed light-time governs the screen between Earth cerulean and Mars mineral iron-oxide.
colors:
  slate-ground: "#111418"
  slate-raised: "#181c22"
  slate-sheet: "#1f242c"
  hairline-rule: "rgba(244, 245, 247, 0.14)"
  hairline-strong: "rgba(244, 245, 247, 0.24)"
  axis-baseline: "rgba(244, 245, 247, 0.28)"
  alabaster-ink: "#f4f5f7"
  alabaster-hover: "#e1e5eb"
  slate-body: "#c4ccd6"
  slate-muted: "#9ba5b4"
  slate-quiet: "#8d97a6"
  earth-cerulean: "#5da3cf"
  earth-cerulean-text: "#8dbfe0"
  mars-oxide: "#d47152"
  mars-oxide-text: "#e2967e"
  mars-wash: "rgba(212, 113, 82, 0.04)"
  moratorium-ochre: "#d9a441"
  moratorium-ochre-text: "#e5be6e"
  error-crimson: "#e56b70"
  error-crimson-text: "#ee9296"
typography:
  display-amount:
    fontFamily: "'Host Grotesk Variable', 'Host Grotesk', system-ui, -apple-system, sans-serif"
    fontSize: "clamp(3.35rem, 6.67vw, 6rem)"
    fontWeight: 700
    lineHeight: 1
    letterSpacing: "-0.04em"
  page-title:
    fontFamily: "'Host Grotesk Variable', 'Host Grotesk', system-ui, -apple-system, sans-serif"
    fontSize: "clamp(2.4rem, 4.4vw, 3.6rem)"
    fontWeight: 700
    lineHeight: 1
    letterSpacing: "-0.035em"
  amount-input:
    fontFamily: "'Host Grotesk Variable', 'Host Grotesk', system-ui, -apple-system, sans-serif"
    fontSize: "2.5rem"
    fontWeight: 700
    letterSpacing: "-0.03em"
  hero-route:
    fontFamily: "'Host Grotesk Variable', 'Host Grotesk', system-ui, -apple-system, sans-serif"
    fontSize: "clamp(1.35rem, 2.25vw, 2rem)"
    fontWeight: 500
    lineHeight: 1.18
    letterSpacing: "-0.02em"
  status-value:
    fontFamily: "'Host Grotesk Variable', 'Host Grotesk', system-ui, -apple-system, sans-serif"
    fontSize: "1.5rem"
    fontWeight: 600
    letterSpacing: "-0.02em"
  section-heading:
    fontFamily: "'Host Grotesk Variable', 'Host Grotesk', system-ui, -apple-system, sans-serif"
    fontSize: "1.125rem"
    fontWeight: 600
    letterSpacing: "-0.015em"
  body:
    fontFamily: "'Host Grotesk Variable', 'Host Grotesk', system-ui, -apple-system, sans-serif"
    fontSize: "1rem"
    fontWeight: 400
    lineHeight: 1.58
  body-prose:
    fontFamily: "'Host Grotesk Variable', 'Host Grotesk', system-ui, -apple-system, sans-serif"
    fontSize: "0.90625rem"
    fontWeight: 400
    lineHeight: 1.68
  nav-label:
    fontFamily: "'Host Grotesk Variable', 'Host Grotesk', system-ui, -apple-system, sans-serif"
    fontSize: "0.875rem"
    fontWeight: 500
  register-meta:
    fontFamily: "'Host Grotesk Variable', 'Host Grotesk', system-ui, -apple-system, sans-serif"
    fontSize: "0.78125rem"
    fontWeight: 400
  mono-telemetry:
    fontFamily: "'Source Code Pro', ui-monospace, SFMono-Regular, Menlo, monospace"
    fontSize: "0.8125rem"
    fontWeight: 400
  micro-label:
    fontFamily: "'Source Code Pro', ui-monospace, SFMono-Regular, Menlo, monospace"
    fontSize: "0.6875rem"
    fontWeight: 400
rounded:
  none: "0px"
spacing:
  container-max: "1440px"
  gutter-x: "clamp(20px, 4.44vw, 64px)"
  header-top: "36px"
  section-gap: "64px"
  grid-gap: "48px"
  panel-pad: "28px"
  register-pad-y: "18px"
  control-pad-y: "14px"
  touch-min: "44px"
components:
  button-primary:
    backgroundColor: "{colors.alabaster-ink}"
    textColor: "{colors.slate-ground}"
    typography: "{typography.nav-label}"
    rounded: "{rounded.none}"
    padding: "13px 24px"
  button-primary-hover:
    backgroundColor: "{colors.alabaster-hover}"
    textColor: "{colors.slate-ground}"
    rounded: "{rounded.none}"
  button-secondary:
    backgroundColor: "transparent"
    textColor: "{colors.alabaster-ink}"
    typography: "{typography.nav-label}"
    rounded: "{rounded.none}"
    padding: "13px 22px"
  button-quiet:
    backgroundColor: "transparent"
    textColor: "{colors.slate-muted}"
    typography: "{typography.register-meta}"
    rounded: "{rounded.none}"
    padding: "6px 0"
  button-quiet-danger:
    backgroundColor: "transparent"
    textColor: "{colors.error-crimson-text}"
    typography: "{typography.register-meta}"
    rounded: "{rounded.none}"
    padding: "6px 0"
  nav-link:
    backgroundColor: "transparent"
    textColor: "{colors.slate-muted}"
    typography: "{typography.nav-label}"
    rounded: "{rounded.none}"
    padding: "6px 0"
  nav-link-active:
    backgroundColor: "transparent"
    textColor: "{colors.alabaster-ink}"
    typography: "{typography.nav-label}"
    rounded: "{rounded.none}"
    padding: "6px 0"
  scenario-toggle:
    backgroundColor: "transparent"
    textColor: "{colors.slate-quiet}"
    typography: "{typography.register-meta}"
    rounded: "{rounded.none}"
    padding: "2px 0 3px"
  quote-sheet:
    backgroundColor: "{colors.slate-raised}"
    textColor: "{colors.alabaster-ink}"
    rounded: "{rounded.none}"
    padding: "28px"
  text-input:
    backgroundColor: "{colors.slate-raised}"
    textColor: "{colors.alabaster-ink}"
    typography: "{typography.mono-telemetry}"
    rounded: "{rounded.none}"
    padding: "9px 12px"
    height: "40px"
  xray-drawer:
    backgroundColor: "{colors.slate-sheet}"
    textColor: "{colors.alabaster-ink}"
    rounded: "{rounded.none}"
    width: "min(760px, 100vw)"
  xray-close:
    backgroundColor: "transparent"
    textColor: "{colors.alabaster-ink}"
    rounded: "{rounded.none}"
    size: "40px"
  edge-button:
    backgroundColor: "{colors.slate-raised}"
    textColor: "{colors.slate-body}"
    typography: "{typography.micro-label}"
    rounded: "{rounded.none}"
    padding: "7px 11px"
  edge-button-active:
    backgroundColor: "{colors.alabaster-ink}"
    textColor: "{colors.slate-ground}"
    typography: "{typography.micro-label}"
    rounded: "{rounded.none}"
    padding: "7px 11px"
  preset-button:
    backgroundColor: "transparent"
    textColor: "{colors.slate-body}"
    typography: "{typography.micro-label}"
    rounded: "{rounded.none}"
    padding: "6px 12px"
---

# Design System: Bank of Mars

## Overview

**Creative North Star: "The Calibrated Architectural Monograph"**

Bank of Mars renders an interplanetary banking concept as a quiet, matte graphite-slate architectural monograph where real elapsed light-time governs the geometry of the screen. Earth's outbound leg sits in matte cerulean, while Mars's local finality, return acknowledgement, and brand anchor carry mineral iron-oxide (`#D47152`) from the user steer `"add a tone of mars"`. Every visual register stays flat, hairline-ruled, and razor-sharp, separating calm storytelling from deep ledger telemetry disclosed only inside the **Ledger X-Ray** drawer.

The system deliberately rejects retired and off-world vocabularies: espresso `#120F0D` / bone `#EDE5D8` / peach-coral `#FF8A60` palettes, `Newsreader` italics, `JetBrains Mono` as a blanket UI face, matte putty `#E5E2DC` neo-brutalist boxes, OLED neon accents, Linear/Stripe `#F4F5F7` + `Inter` templates, Monzo terracotta/mint pill chrome, decorative glowing halos or blur filters, rounded pill containers, kickers or eyebrows above headings, gratuitous section numbers, cards nested inside cards, and negative defensive copy (`"no fake..."`).

**Key Characteristics:**
- Matte cool graphite-slate surfaces (`#111418`, `#181C22`, `#1F242C`) layered strictly by tone and `1px` translucent alabaster hairlines, with zero drop shadows.
- Two calibrated planetary accents — Earth cerulean (`#5DA3CF`) and Mars mineral iron-oxide (`#D47152`) — paired with state-specific moratorium ochre (`#D9A441`) and error crimson (`#E56B70`).
- Self-hosted `Host Grotesk Variable` for display, currency figures, and prose, paired with `Source Code Pro` strictly for clocks, orbital telemetry, `OWLT`, `MSD`/`MTC`/`LMST`, `SEP°`, and double-entry ledger tables.
- Seven geometric survey marks (`■`, `○`, `◆`, `●`, cerulean `●`, `▲`, `✕`) that always pair with explicit text labels so status is never communicated by color alone.
- Zero border radius (`0px`) throughout, outer-corner navigation without toolbars, and progressive rear-panel disclosure via the collapsible **Ledger X-Ray** sheet.

## Colors

A dark, desaturated graphite-slate ground carries high-contrast alabaster ink while reserving cerulean, mineral iron-oxide, ochre, and crimson strictly for planetary direction and operational state.

### Primary
- **Mars Mineral Iron-Oxide** (`--mars`, `#D47152`; contrast `5.53:1` on `#111418`, `5.12:1` on `#181C22`, `4.66:1` on `#1F242C`): Mars brand dot, active nav/corridor underline, Mars processing segment, dashed return-light span, credited/ACK diamond mark, input caret, and Ledger X-Ray `+` glyph; introduced via the user steer `"add a tone of mars"`.
- **Mars Oxide Text** (`--mars-text`, `#E2967E`; contrast `7.82:1` on `#111418`, `7.25:1` on `#181C22`, `6.61:1` on `#1F242C`): Elevated text tint for Mars axis labels, credit-side ledger entries, return-light span captions, and hover text on the X-Ray trigger.
- **Mars Radial Wash** (`--mars-wash`, `rgba(212, 113, 82, 0.04)`): Single matte radial gradient (`ellipse 72% 62% at 88% 26%`) anchored exclusively behind the upper-right Mars side of the Journey shell, capped at `4%` opacity.

### Secondary
- **Earth Cerulean** (`--earth`, `#5DA3CF`; contrast `6.69:1` on `#111418`, `6.19:1` on `#181C22`, `5.65:1` on `#1F242C`): Solid outbound light-time span, post-moratorium drain span, `link-up` status circle, `Clear 2026` active underline, clearing-out bar fill, and global `:focus-visible` outline (`2px solid`, `3px` offset).
- **Earth Cerulean Text** (`--earth-text`, `#8DBFE0`; contrast `9.38:1` on `#111418`, `8.68:1` on `#181C22`, `7.91:1` on `#1F242C`): High-contrast text tint for outbound span labels, debit-side ledger entries, journal balance totals, and informational callout strips.

### Tertiary
- **Moratorium Ochre** (`--ochre`, `#D9A441`; contrast `8.21:1` on `#111418`, `7.60:1` on `#181C22`, `6.93:1` on `#1F242C`): Solar conjunction blackout band (translucent `14%` fill with `60%` top/bottom rule), `▲` moratorium mark, vertical spine override, and `Conjunction 2028` active toggle underline.
- **Moratorium Ochre Text** (`--ochre-text`, `#E5BE6E`; contrast `10.48:1` on `#111418`, `9.71:1` on `#181C22`, `8.85:1` on `#1F242C`): High-contrast moratorium copy in the bottom register, axis header, status cell, and callout strips.
- **Error Crimson** (`--crimson`, `#E56B70`; contrast `5.86:1` on `#111418`, `5.43:1` on `#181C22`, `4.95:1` on `#1F242C`): `✕` error mark, suspense clearing bar fill, and CoP override checkbox accent.
- **Error Crimson Text** (`--crimson-text`, `#EE9296`; contrast `8.08:1` on `#111418`, `7.48:1` on `#181C22`, `6.82:1` on `#1F242C`): `DEAD_LETTER`, `BREAK_DETECTED`, quiet danger actions, and error alert callouts.

### Neutral
- **Slate Ground** (`--bg`, `#111418`): Root canvas, sticky bottom register, SVG hollow-mark knockouts, and dark ink on inverted primary buttons (`16.93:1` on `#F4F5F7`, `14.61:1` on `#E1E5EB`).
- **Slate Raised** (`--bg-raised`, `#181C22`): Quote sheet, form controls, share box, callout strips, clearing tracks, edge-state buttons, and Ledger X-Ray header.
- **Slate Sheet** (`--bg-sheet`, `#1F242C`): Slide-over **Ledger X-Ray** drawer canvas.
- **Alabaster Ink** (`--ink`, `#F4F5F7`; `16.93:1` / `15.68:1` / `14.29:1` across the three surfaces): Hero currency amount, primary headings, active links, `settled` solid circle, Earth brand ring, and inverted primary button fill.
- **Alabaster Hover** (`#E1E5EB`; `14.61:1` with `#111418` text): Primary button hover state fill.
- **Slate Body** (`--ink-body`, `#C4CCD6`; `11.39:1` / `10.55:1` / `9.62:1`): Reading prose, FAQ answers, summary paragraphs, and queued square stroke.
- **Slate Muted** (`--ink-muted`, `#9BA5B4`; `7.42:1` / `6.87:1` / `6.26:1`): Secondary navigation, route subtitle, table headers, register copy, and definition-list keys.
- **Slate Quiet** (`--ink-quiet`, `#8D97A6`; `6.25:1` / `5.79:1` / `5.28:1`): Disclosures, axis metadata, field hints, inactive scenario toggles, and telemetry labels.
- **Hairline Rule** (`--line`, `rgba(244, 245, 247, 0.14)`): Primary `1px` course dividers, table row rules, and panel borders.
- **Hairline Strong** (`--line-strong`, `rgba(244, 245, 247, 0.24)`): Input borders, drawer perimeter, vertical separators in the register, and total row dividers.
- **Axis Baseline** (`--line-axis`, `rgba(244, 245, 247, 0.28)`): Horizontal timeline centerline and mobile vertical spine rail.

### Measured Contrast Matrix

| Foreground Token | Hex | On `#111418` (`--bg`) | On `#181C22` (`--bg-raised`) | On `#1F242C` (`--bg-sheet`) |
| --- | --- | --- | --- | --- |
| `--ink` | `#F4F5F7` | `16.93:1` | `15.68:1` | `14.29:1` |
| `--ink-body` | `#C4CCD6` | `11.39:1` | `10.55:1` | `9.62:1` |
| `--ink-muted` | `#9BA5B4` | `7.42:1` | `6.87:1` | `6.26:1` |
| `--ink-quiet` | `#8D97A6` | `6.25:1` | `5.79:1` | `5.28:1` |
| `--earth` | `#5DA3CF` | `6.69:1` | `6.19:1` | `5.65:1` |
| `--earth-text` | `#8DBFE0` | `9.38:1` | `8.68:1` | `7.91:1` |
| `--mars` | `#D47152` | `5.53:1` | `5.12:1` | `4.66:1` |
| `--mars-text` | `#E2967E` | `7.82:1` | `7.25:1` | `6.61:1` |
| `--ochre` | `#D9A441` | `8.21:1` | `7.60:1` | `6.93:1` |
| `--ochre-text` | `#E5BE6E` | `10.48:1` | `9.71:1` | `8.85:1` |
| `--crimson` | `#E56B70` | `5.86:1` | `5.43:1` | `4.95:1` |
| `--crimson-text` | `#EE9296` | `8.08:1` | `7.48:1` | `6.82:1` |

### Named Rules
**The Two-Planet Signal Rule.** Reserve Earth cerulean (`#5DA3CF`) strictly for outbound Earth-to-Mars motion, link-up health, debit-side clearing, and keyboard focus; reserve Mars mineral iron-oxide (`#D47152`) strictly for Mars arrival, return ACK motion, credit-side clearing, and brand/selection anchors. Do not swap planetary hues or add decorative gradients beyond the `4%` right-edge wash.
**The Text-Tint Separation Rule.** Use the base accent hexes (`#5DA3CF`, `#D47152`, `#D9A441`, `#E56B70`) for marks, strokes, bars, and rules; switch to their lifted `-text` counterparts (`#8DBFE0`, `#E2967E`, `#E5BE6E`, `#EE9296`) whenever colored copy appears on `#111418`, `#181C22`, or `#1F242C` so every text pairing holds strong readability (`>=6.61:1` across all surfaces).

## Typography

**Display & Body Font:** Self-hosted `Host Grotesk Variable` (via `@fontsource-variable/host-grotesk/wght.css`, fallback `Host Grotesk, system-ui, -apple-system, sans-serif`) carries headlines, monumental currency figures, navigation, buttons, and reading prose with crisp neo-grotesk geometry and `tabular-nums lining-nums` so large sums never inherit dotted-zero monospace styling.

**Telemetry & Ledger Font:** Self-hosted `Source Code Pro` (via `@fontsource/source-code-pro` Latin `400`, `500`, and `600`, fallback `ui-monospace, SFMono-Regular, Menlo, monospace`) is strictly confined to UTC/LMST clocks, `OWLT`, `MSD`/`MTC`, `SEP°`, axis ticks, preset/edge controls, `ErrorResponse` codes, and double-entry T-account figures with `tabular-nums`.

Zero runtime Google Fonts or external CDN font requests are made; all `.woff2` assets bundle offline with the application.

### Hierarchy
- **Display Amount** (Bold `700`, `clamp(3.35rem, 6.67vw, 6rem)`, line-height `0.94`, tracking `-0.04em`, `tabular-nums lining-nums`): Hero `MRS 150.00` value; pairs with `aria-label="150.00 Ares"` so screen readers pronounce the currency name instead of `"Mrs."`.
- **Page Title** (Bold `700`, `clamp(2.4rem, 4.4vw, 3.6rem)`, line-height `1`, tracking `-0.035em`): Top-level titles on Send, Status, and Architecture views.
- **Amount Input** (Bold `700`, `40px` / `2.5rem`, tracking `-0.03em`, `tabular-nums lining-nums`): Live transfer amount entry on `/send`.
- **Hero Route** (Medium `500`, `clamp(1.35rem, 2.25vw, 2rem)`, line-height `1.18`, tracking `-0.02em`): `Solihull, UK to Gale Crater, Mars` sub-line beneath the display amount.
- **Status Value** (SemiBold `600`, `24px` / `1.5rem`, tracking `-0.02em`): Four-column summary readouts on `/status`.
- **Section Heading** (SemiBold `600`, `18px` / `1.125rem`, tracking `-0.015em`): View subsections and **Ledger X-Ray** drawer title.
- **Body** (`400`, `16px` / `1rem`, line-height `1.58`, measure `44ch`–`56ch`): Hero summary and subpage leads.
- **Body Prose** (`400`, `14.5px` / `0.90625rem`, line-height `1.68`, measure `68ch`–`72ch`): Architecture articles and FAQ explanations.
- **Nav & Action Label** (Medium `500`–Bold `700`, `14px` / `0.875rem`): Top navigation links (`500`, active `600`), primary buttons (`700`), secondary buttons (`600`), and corridor tabs.
- **Register Meta** (`400`–`600`, `12.5px` / `0.78125rem`): Sticky bottom register clocks, link state, scenario toggles, and quiet text buttons.
- **Mono Telemetry** (`Source Code Pro`, `400`, `13px` / `0.8125rem`): Data tables, clearing rows, telemetry values, and form controls.
- **Micro-Label Floor** (`Source Code Pro` or `Host Grotesk`, `11px` / `0.6875rem`–`12px`): Axis span captions, telemetry labels, and disclosure notes (`11.5px`). Nothing in the interface drops below `11px`.

### Named Rules
**The Monospace Boundary Rule.** Keep `Host Grotesk Variable` for currency hero figures, prose, and UI labels; switch to `Source Code Pro` only when displaying timekeeping coordinates, orbital telemetry, API codes, or tabular accounting columns. Audit check: no `h1`, `h2`, or prose paragraph uses `var(--font-mono)`.
**The 11px Floor Rule.** Never set `font-size` below `11px` (`0.6875rem`); disclosures sit at `11.5px`, register metadata at `12.5px`, and micro telemetry labels at `11px`.

## Layout

All views sit within a centered `1440px` (`--max-w`) container using fluid horizontal gutters of `clamp(20px, 4.44vw, 64px)` (`--pad-x`), outer-corner navigation (`36px` top padding desktop, `20px` on `<=640px`), and stratified `1px` horizontal hairline courses instead of enclosed card grids.

- **Journey Stage (`>=768px`):** Fills `min-height: calc(100svh - 140px)` with vertically centered rhythm: asymmetric hero band (`1.25fr / 0.75fr`, `48px` gap, bottom-aligned) followed `64px` lower by the full-width proportional horizontal axis (`214px` wrapper, `132px` ruled band, baseline at `66px`).
- **Proportional `1,668s` Crossing Axis (`clear2026`):** Maps exact elapsed duration percentages directly onto CSS coordinates — `0%` Queued (`11m 00s` cancel window, `39.6%` width) → `39.6%` Dispatched (`8m 09s` outbound solid `#5DA3CF`, `29.3%` width) → `68.9%` Credited on Mars (`30s` Mars processing solid `#D47152`, `1.8%` width) → `70.7%` ACK signed (`8m 09s` dashed `#D47152` return, `29.3%` width) → `100%` Settled.
- **Conjunction Axis (`conj2028`):** Allocates `96%` width to the `14-sol` moratorium band (`#D9A441` tint) and `4%` to the post-lift drain (`#5DA3CF`).
- **Secondary View Grids:** Journey controls (`1.15fr / 0.85fr`, `48px` gap), Send layout (`1.15fr / 0.85fr`, `56px` gap), Status summary (`repeat(4, minmax(0, 1fr))` ruled cells with no outer box), Clearing bars (`minmax(180px, 240px) minmax(0, 1fr) minmax(130px, auto)`), and Architecture articles / glossary (`2` equal columns, `48px` gap).
- **Sticky Bottom Register:** Pinned `position: sticky; bottom: 0` on desktop (`>=768px`) with `18px 20px` vertical padding, separating Earth/Mars clocks, link state, and scenario toggles on the left from the persistent `Illustrative scenario · Seeded demo data` disclosure and `Ledger X-Ray +` trigger on the right.

### Responsive Breakpoints & Touch Floor
- **`<=1024px`:** Collapses `.hero-band`, `.send-layout`, `.page-head`, `.journey-controls-band`, and `.arch-grid` to `1` column (`28px` gap); folds `.status-summary-row` into a `2x2` hairline grid.
- **`<=768px`:** Hides the horizontal `.axis-track-wrap` and reveals the `.axis-vertical` vertical spine (`30px` left rail, `2px` midline turning `#D9A441` during moratorium); unpins `.bottom-register` to `position: static`; drops vertical dividers on `.reg-scenarios` and `.xray-trigger`; collapses glossary and clearing bar rows to `1` column and `.telemetry-strip` to `2` columns.
- **`<=640px`:** Wraps `.site-nav` beneath the brand row with a top hairline; stacks `.status-summary-row` to `1` column; tightens drawer horizontal padding to `20px`; enforces a `min-height: 44px` hit target floor across `.nav-link`, `.brand-btn`, `.btn-primary`, `.btn-secondary`, `.btn-quiet`, `.inline-select`, `.text-input`, `.scen-btn`, `.xray-trigger`, `.corridor-btn`, `.preset-btn`, `.drawer-close`, and `.edge-btn`.

## Elevation & Depth

Bank of Mars uses **flat tonal layering with zero drop shadows** and zero backdrop blur decoration. Hierarchy comes strictly from three cool graphite-slate planes stepped gently apart in lightness (`#111418` → `#181C22` → `#1F242C`) bounded by `1px` alabaster hairlines (`14%` standard, `24%` strong).

- **Ground Plane (`--bg`, `#111418`):** Page canvas, bottom register, and hollow SVG interiors.
- **Raised Plane (`--bg-raised`, `#181C22`):** Quote sheet, share box, callout strips, inputs, edge buttons, and drawer header (`1.08:1` tonal step framed by `--line`).
- **Overlay Sheet Plane (`--bg-sheet`, `#1F242C`):** Right-aligned **Ledger X-Ray** slide-over drawer (`min(760px, 100vw)`) separated by a `1px solid --line-strong` left edge over a flat `rgba(10, 12, 16, 0.72)` scrim.
- **Atmospheric Accent (not elevation):** A single non-glowing radial gradient (`--mars-wash`, `rgba(212, 113, 82, 0.04)`) sits quietly behind the upper-right Mars edge on the Journey view.

**Shadow Vocabulary:** None (`box-shadow` is never used).

### Motion & Reduced Motion
Motion is crisp, directional, and sparse, using one shared easing curve (`--ease-out-expo: cubic-bezier(0.16, 1, 0.3, 1)`):
- **Signal packet travel:** `left 0.58s var(--ease-out-expo)` across the horizontal axis during replay.
- **Ledger X-Ray drawer arrival:** `@keyframes drawer-in` translating `36px → 0` with opacity `0.92 → 1` over `0.28s var(--ease-out-expo)`.
- **Skip link reveal:** `transform 0.2s var(--ease-out-expo)`.
- **Interactive state transitions:** `0.16s`–`0.18s` color, border-color, and background shifts on links, toggles, and buttons.
- **Reduced motion:** `@media (prefers-reduced-motion: reduce)` clamps all animations and transitions to `0.01ms` (`1` iteration) and resets `scroll-behavior` to `auto`.

### Named Rules
**The Flat Monograph Rule.** Express depth through `#111418` → `#181C22` → `#1F242C` surface steps and `1px` hairlines — never with `box-shadow`, glowing borders, blur halos, or nested cards inside cards.

## Shapes

Every container, button, input, track, and drawer uses **sharp `0px` corners**. Softened borders, pill badges, and circular buttons are prohibited across the UI. Geometry is reserved exclusively for authored inline SVG brand and status survey marks in `web/src/components/Marks.tsx`, which share uniform `1.6px`–`1.9px` stroke weights and crisp `12×12` / `24×16` viewBoxes.

### Brand Mark (`BrandMark`)
A minimal `24×16` twin-circle geometric mark pairing Earth (hollow alabaster ring: `cx=6.5, cy=8, r=5`, stroke `#F4F5F7`, `1.6px`) with Mars (solid mineral iron-oxide dot: `cx=18, cy=8, r=4`, fill `#D47152`). No legacy monogram or `L09` lockup is used.

### Survey Mark Vocabulary (`SurveyMark`)
Always rendered inline (`aria-hidden="true"`) beside an explicit text label so status never depends on color alone:

| Kind | Glyph | SVG Geometry (`12×12`) | Default Fill / Stroke | Meaning |
| --- | --- | --- | --- | --- |
| `queued` | `■` | Hollow square (`rect 1.5,1.5,9×9`) | Fill `#111418`, stroke `#C4CCD6` (`1.6px`) | Queued / pre-dispatch / cancelled |
| `dispatched` | `○` | Hollow circle (`r=4.5`) | Fill `#111418`, stroke `#F4F5F7` (`1.6px`) | In transit / retrying |
| `credited` | `◆` | Solid diamond (`polygon`) | Fill `#D47152` | Credited on Mars / ACK signed |
| `settled` | `●` | Solid circle (`r=4.8`) | Fill `#F4F5F7` | Final bilateral settlement |
| `link-up` | `●` | Solid small circle (`r=4.2`) | Fill `#5DA3CF` | Link up / outbound signal packet |
| `moratorium` | `▲` | Solid triangle (`polygon`) | Fill `#D9A441` | Solar conjunction moratorium |
| `error` | `✕` | Square-capped cross (`1.9px` stroke) | Stroke `#E56B70` | `DEAD_LETTER` / `BREAK_DETECTED` |

Signal tracks reinforce direction by stroke style as well as hue: outbound Earth-to-Mars transit is a **solid `5px` bar** (`#5DA3CF`), Mars processing is a **solid `4px` bar** (`#D47152`), and the return acknowledgement is a **`3px` dashed rule** (`#D47152`).

### Named Rules
**The Mark-Plus-Label Rule.** Never display a `SurveyMark` or status hue alone; always pair the distinct geometric silhouette with visible text naming the operational state.

## Components

### Header Navigation & Brand Mark
Minimal outer-corner header containing only the `BrandMark` + `Bank of Mars` button on the left and four bare text links (`Journey`, `Send`, `Status`, `Architecture`) on the right (`32px` gap). Zero toolbars, pills, or secondary utility buttons. Active route carries `aria-current="page"`, `#F4F5F7` SemiBold ink, and a `1px` bottom hairline in `#D47152`. Focus uses the global `2px` `#5DA3CF` outline (`3px` offset). A `.skip-link` slides in from above on keyboard focus.

### Buttons (Primary, Secondary, Quiet)
Sharp `0px` architectural controls with clear hierarchy:
- **Primary (`.btn-primary`):** Inverted `#F4F5F7` fill, `#111418` Bold `14px` text, `13px 24px` padding, `1px solid #F4F5F7`. Hover shifts to `#E1E5EB`; disabled uses a matte `#272D36` fill, `#4E5663` border, and `#9BA5B4` text (`opacity: 1`, `5.57:1` contrast) with `cursor: not-allowed` (e.g., `Replay crossing` during conjunction moratorium).
- **Secondary (`.btn-secondary`):** Transparent fill, `#F4F5F7` SemiBold `14px` text, `1px solid #6E7887` (`rgba(244, 245, 247, 0.28)` fallback), `13px 22px` padding. Hover brightens border to `#F4F5F7` with `rgba(244, 245, 247, 0.05)` tint; disabled uses matte `#20252D` fill, `#4E5663` border, and `#9BA5B4` text (`opacity: 1`, `6.18:1` contrast).
- **Quiet (`.btn-quiet` / `.is-danger`):** Unboxed underlined `12.5px` text button in `#9BA5B4` (or `#EE9296` for destructive actions like pre-dispatch cancel), transitioning to `#F4F5F7` (or `#F6B9BC` for danger) on hover; disabled drops underline with `#8D97A6` (`#C98C8F` danger) at `opacity: 1`.

### Proportional Crossing Axis, Scrubber & Orbital Scenes
Full-width calibrated horizontal timeline across `1,668 s` on viewports `>768px` (solid `#5DA3CF` outbound, `#D47152` processing, dashed `#D47152` return, GPU-composited `scaleX` fills and `translate3d` travelling `SurveyMark` packet contained solely inside `.signal-packet-clip` so the `0%` and `100%` endpoint marks and focus rings never clip), paired with a pausable, step-through, keyboard/touch-safe `0 → 1,668 s` scrubber bar and switching cleanly to a ruled vertical spine (`ol.axis-vertical`) at `<=768px`. During `Conjunction 2028`, the horizontal track renders a `96%` `#D9A441` moratorium band beside a `4%` `#5DA3CF` drain segment (labelled expanded for legibility). Below the hero fold on `Journey` and compactly on `Status`, `<HeliocentricOrrery />` and `<AstronautRelay />` (`orbital.css`) render pure GPU `transform`/`opacity` NASA JPL-style linework synced to crossing phase and moratorium state.

### Bottom Register & Scenario Toggles
Full-bleed sticky footer on opaque `#111418` with `1px solid --line-strong` top border (`#9F5459` during open breaks). Displays dual `GMT` / `MSD` / `Gale LMST` clocks, link-health `SurveyMark` + label (`aria-live="polite"`; crimson `#EE9296` `.is-error` overrides ochre/alabaster when `BREAK_DETECTED`), bare underline scenario toggles (`Clear 2026` active underline `#5DA3CF`; `Conjunction 2028` active underline `#D9A441` with `#E5BE6E` text), quiet `Illustrative scenario · Seeded demo data` disclosure, and `Ledger X-Ray +` trigger (`#D47152` monospace `+`).

### Send Controls, Inputs & Quote Sheet
Border-bottom hairline field groups, bare corridor tabs (`2px` `#D47152` active underline on one horizontal row at `<=640px`), monumental transparent `40px` amount input with bottom border and `2px` `#5DA3CF` focus ring, monospace preset buttons, flat `#181C22` `.text-input` / `.inline-select` (`appearance: none` with custom hairline SVG chevron, `min-height: 40px` desktop / `44px` mobile, `16px` mobile font-size to prevent iOS zoom, `#8D97A6` `::placeholder`, `#D47152` caret), and `#181C22` `.quote-sheet` (`28px` padding, `1px solid --line`) holding tabular definition-list rows. Confirmation of Payee override checkbox uses `accent-color: #E56B70`; neutral checkboxes use `#5DA3CF`.

### Status Strip, Clearing Bars & Data Tables
Unboxed 4-column `.status-summary-row` divided only by vertical `1px` hairlines (`--line`). Gross clearing exposures display as `12px` sharp flat tracks (`#181C22`, `1px solid --cz-border-control`) filled with `#5DA3CF` (`EARTH_CLEARING_OUT`), `#D47152` (`EARTH_CLEARING_IN`), and `#E56B70` (`SUSPENSE`, rendering a `2px` hairline tick labelled `<0.1% (not to scale)` when nonzero below `0.5%`). Data tables restack into hairline key-value rows at `<=640px` so primary numeric figures remain visible without horizontal scroll. FAQ `<details>` rows display crisp right-aligned `+` / `−` disclosure indicators.

### Ledger X-Ray Drawer & Edge-State Controls
Right-aligned modal dialog (`role="dialog"`, `aria-modal="true"`, `min(760px, 100vw)`, `#1F242C`, `isolation: isolate; contain: paint` opaque body, background `inert` + `body` scroll lock) trapping `Tab` focus, moving initial focus to the `44×44` outlined close button, dismissing on `Escape` or backdrop click, and restoring focus to the `Ledger X-Ray` trigger on close. Separates neutral **Scenario** switches (`Clear 2026`, `Conjunction 2028`) from semantic **Simulate fault** controls (`RETRYING` ochre gated to `IN_TRANSIT`; `DEAD_LETTER` and `BREAK_DETECTED` muted crimson; `Reset` right-aligned), alongside softer error-preview chips for all `16` `ErrorResponse` codes, a flat `3×3` hairline telemetry matrix, and verified `ΣDR = ΣCR` T-account journal tables.

*(Integrated refinement layers in `web/src/styles/`: `tokens.css`, `app.css`, `orbital.css`, `pass-layout.css`, `pass-colorize.css`, `pass-typeset.css`, and `pass-adapt.css`, loaded in that order.)*

### Callout Strips
Flat `#181C22` inline alert strips (`14px 16px` padding, `1px` border) tinted strictly by severity: informational Earth (`rgba(93, 163, 207, 0.5)` border, `#8DBFE0` text), moratorium ochre (`rgba(217, 164, 65, 0.55)` border, `#E5BE6E` text), and error crimson (`rgba(229, 107, 112, 0.58)` border, `#EE9296` text).

## Do's and Don'ts

### Do:
- **Do** keep surfaces flat across the three cool slate steps (`#111418`, `#181C22`, `#1F242C`) framed by `1px` alabaster hairlines (`rgba(244, 245, 247, 0.14)` / `0.24`).
- **Do** pair Earth cerulean (`#5DA3CF` / `#8DBFE0`) strictly with outbound transit, link-up state, debit legs, and focus rings, and Mars mineral iron-oxide (`#D47152` / `#E2967E`) strictly with Mars arrival, return ACK legs, credit legs, and brand/active underlines.
- **Do** pair every `SurveyMark` (`■`, `○`, `◆`, `●`, `▲`, `✕`) with explicit text so status never relies on color alone, and pair `MRS` display figures with `aria-label="... Ares"` for screen readers.
- **Do** self-host `Host Grotesk Variable` for display/currency/prose (with `tabular-nums lining-nums`) and confine `Source Code Pro` strictly to clocks, telemetry, `OWLT`, `MSD`/`MTC`/`LMST`, `SEP°`, codes, and ledger tables.
- **Do** maintain the `>=11px` micro-label floor, `>=44px` interactive target height at `<=640px`, focus trapping with `Escape` restore on the **Ledger X-Ray** drawer, and `@media (prefers-reduced-motion: reduce)` clamping.
- **Do** preserve the quiet `Illustrative scenario · Seeded demo data` disclosure and calm affirmative copy describing asynchronous settlement causality.

### Don't:
- **Don't** introduce retired palettes or themes — zero espresso `#120F0D` / bone `#EDE5D8` / peach-coral `#FF8A60`, zero matte putty `#E5E2DC` neo-brutalist boxes, zero OLED neon, zero Linear/Stripe `#F4F5F7` + `Inter`, and zero Monzo terracotta/mint pill chrome.
- **Don't** use `Newsreader` italic or blanket `JetBrains Mono` across UI copy, headings, or monumental currency amounts.
- **Don't** add `box-shadow`, glowing halos, blur filters, rounded corners (`>0px`), pill chips, or cards nested inside cards.
- **Don't** place kickers or eyebrows above headings, add section numbers where sequencing does not demand them, or write defensive negative copy (`"no fake..."`).
- **Don't** drop below `11px` text, leave buttons under `44px` tall on mobile (`<=640px`), bypass the `2px solid #5DA3CF` focus ring, or show Earth receipt confirmation before the return ACK arrives.
- **Don't** reintroduce legacy `docs/design/` artifacts or `L09` wordmarks; use the minimal `24×16` twin-circle `BrandMark`.
