---
name: Paisa
description: Your bank SMS, printed on a receipt roll.
colors:
  ground: "#DCDCD5"
  ground-night: "#26282C"
  chrome-ink: "#1C1C1A"
  chrome-ink-night: "#ECECE6"
  chrome-sub: "#5C5C56"
  chrome-sub-night: "#A3A39C"
  nav: "#EDEDE8"
  nav-night: "#1B1C1F"
  slot: "#2B2B2B"
  slot-night: "#0F1012"
  paper: "#FBFBF8"
  paper-tint: "#EDEDE6"
  ink: "#1C1C1A"
  faded-ink: "#5C5C56"
  hairline: "#E2E2DC"
  leader: "#A3A39C"
  highlighter: "#FFD45C"
  highlight: "#FFE9A8"
  warn-red: "#B3261E"
typography:
  all:
    fontFamily: "Space Mono, monospace"
    weights: "400 (mono.ttf), 700 (mono-bold.ttf)"
  wordmark: "20sp bold, 0.04em"
  month: "14sp bold, 0.16em"
  line: "14sp"
  sub-line: "12sp, faded ink"
  section: "13sp bold capitals, 0.14em, centred"
  nav-label: "10sp bold capitals, 0.06em"
rounded:
  paper: "0dp"
  button: "2dp"
  nav-pill: "16dp"
  add-button: "28dp (round)"
spacing:
  paper-inset: "18dp"
  paper-padding: "18dp"
  touch: "48dp"
---

# Design System: Paisa

## Overview

**Creative North Star: "Thermal Roll"** (approved 2026-12-05, replaced "Passbook")

- The app is a receipt that prints out of a slot. A dark slot bar sits under the top bar. The paper comes out from under it and ends in a torn (zigzag) edge.
- The paper and its ink are the same in light and dark. Only the chrome (ground, top bar, nav) follows the theme. So dark mode never puts light text on the paper.
- Settings > Theme: System (default), Light, Dark. Prefs `theme` (0/1/2).

## Colors

- **Chrome** (`T.bg`, `chromeInk`, `chromeSub`, `navBg`, `slot`): follows the theme.
- **Paper** (`T.surface`, `ink`, `sub`, `divider`, `outline`): fixed. A thermal printer has one ink, so `accent()`, `income()` and `expense()` are all ink.
- **Highlighter yellow** (`T.primary`): the add button, the selected nav pill, the one filled button on a sheet (Save, Done), and the yellow dot in the logo.
- **Highlight** (`T.selected`): a new entry's row tint (until it was on screen once, prefs `seen`) and the selected category tile.
- **Warn red** (`T.warn`): a negative Net or balance ("DR"), the overspend line and Delete. Nothing else.
- **Category inks** (`T.chartColor`): black, yellow and greys first, then darker tints. Used in the donut and its key.

**The One Ink Rule.** Money in is not green. It prints bold with "+" (rows) or "CR" (balances).

## Logo

- A torn receipt slip with three printed lines and a yellow dot for the newest entry. No script letter, no coin.
- `ic_mark`: paper slip, ink outline, used in the top bar (26 dp) and the splash (104 dp).
- Launcher: `ic_launcher_fg` is a dark slip on the yellow `icon_bg`, lines and dot cut out (evenOdd). `ic_mono` is the same single path for themed icons. The slip is 40 x 50 dp, inside the 66 dp safe zone.

## Typography

- One face for everything: Space Mono, Regular and Bold (SIL OFL, `docs/fonts/OFL-SpaceMono.txt`). It has the rupee sign. Mono digits are tabular, so do not set `tnum`.
- Dialog titles and buttons get the face through `AlertDialog.mono()`. Call it after every `show()` (`sheet()` calls it).

**The Receipt Line Rule.** A money line is label, dotted leader, amount (`receiptLine`). The label ellipsizes. The amount never wraps. Amounts use `pbAmount` (Indian grouping, two decimals, no rupee sign). Use `money()` only in running text and TalkBack.

## Layout

- Top bar: logo, "paisa", then search, scan and settings. Under it: the slot (14 dp, 12 dp side margins), then the paper (18 dp side margins, 18 dp padding).
- Month header on the paper: previous arrow, centred month in spaced capitals, a sub line ("READ 5 DEC 20:45" or "CLOSED 30 NOV"), next arrow.
- **Transactions:** the sort box (2 dp ink border, "** N ENTRIES TO SORT · ₹X **"), then day heads ("-- TODAY --") and receipt lines. No totals.
- **Accounts:** THIS MONTH (opening, spent, income, net, transfers and card bills, closing), a dashed rule, then BALANCES as receipt lines.
- **Analyse:** Spends/Income segmented, category block bars, TOTAL, saved line, TOP SPENDS, SPEND BY CATEGORY donut.
- Bottom nav: TRANSACTIONS, ACCOUNTS, ANALYSE. The selected tab has a yellow pill. On Transactions a round yellow add button floats at the bottom right; it hides on scroll down and shows on scroll up.
- Blocks of the receipt are split by a dashed rule (`rule()`). Every touch target is 48 dp or more.

## Components

- **Segmented:** 2 dp ink border; the selected segment is an ink fill with paper text; labels in capitals.
- **Button:** 2 dp corner. Filled = yellow with ink text.
- **Field:** 56 dp, 1 dp leader-grey outline, label over value, chevron.
- **Sheets** (`AlertDialog.sheet()`): add/edit entry, category picker, choosers. Bottom, full width, `PaperDrawable` torn top edge, slide-up `SheetAnim`. Settings uses `sheet(full = true)`.
- **Category picker:** tiles three a row (glyph and name), a search box on top, the current category highlighted. New categories are added in Settings, not here.
- **Torn edge:** `ZigzagView` at the end of the roll.

## Motion

- **Splash:** the slip feeds out of the slot in 8 steps, "paisa" prints one letter at a time (`PrintWordView`, drawn on a canvas), the date line fades in, then the slip tears off (drops 40 dp, tilts -3 degrees, fades). Each step starts at the end of the one before. A 4000 ms safety close stays.
- **Paper feed:** on tab or month change the roll drops 58 dp in 9 steps (`feed`, `steps(9)`). `render(false)` on resume does not feed.
- **Print:** a new entry's line shows left to right in 24 steps, then flashes yellow and settles to the highlight (`printIn`). At most 5 lines, only on `render(true)`.
- **Analyse:** block bars print in and the donut sweeps open together (900 ms).
- The system "remove animations" setting skips all of it.

## Do's and Don'ts

### Do:
- **Do** print every money figure as a receipt line or in the statement column.
- **Do** keep the paper colours fixed in both themes.
- **Do** keep text at 4.5:1 or more on the paper.

### Don't:
- **Don't** add a second colour of ink for money in or out.
- **Don't** put cards or boxes on the paper. Use dashed rules and spacing.
- **Don't** use warn red outside negative money and Delete.
