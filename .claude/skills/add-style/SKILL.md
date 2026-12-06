---
name: add-style
description: Add or change a style family or colour (board, pawns, die, or background) end to end - registry ids and locks, the art in the catalogue, names and strings, matching families across categories, fonts and asset licences, motion and reduced motion, renders for approval, frame cost, and the docs. Use for any new or reworked table art.
---

# Adding a style

How to draw it is `STYLE_ART.md` (read "Working with the maintainer on art", the category's section, and "Shipping a
style" first). What a style is, the families, and their locks are `DESIGN.md`, "Table art". This is the whole job in
order, including what those leave to other docs.

## 1. Agree it first

Name, colours, category, and lock with the maintainer. Then **renders before any code is wired** (`render` skill):
every colour, every state, close-ups, and animations as labelled sheets. Expect rounds; the maintainer reviews
close-ups and frame cost.

## 2. The registry (`game/style/StyleRegistries.kt`)

- A `StyleGroup` in the category's registry (`BoardStyleRegistry`, `PawnStyleRegistry`, `DiceStyleRegistry`,
    `TableBackgroundRegistry`), or `StyleVariant`s in an existing group. Order is the Styles page's order.
- **Ids** are the family's key plus the colour's (`style_family_glitter` + `style_colour_gold` = `glitter_gold`),
    **permanent once released**. Restyling a shipped one keeps its id (Token took Peg's `peg_stained`).
- **The lock** (`StyleUnlock`): a family with a same-named counterpart in another category takes **its** lock
    (`StyleRegistryTest` checks every name across categories); otherwise an `AchievementCount` no other family uses
    where possible, at most 100 and within the achievements there are; or a `SpecificAchievement`; a secret colour via
    `StyleVariant.secretAchievement`. Classic is first and free. Say in the report which lock was picked.
- **Strings**: `style_family_<key>`, `style_colour_<key>` (reuse an existing colour name where it fits; British
    spelling). `StyleNamesTest` checks every name has its text.

## 3. The art (`ui/style/`)

- The class in its family file (boards: `BoardFamilies.kt`/`PlayfulBoardFamilies.kt` as a `LayeredBoardStyle`; pawns:
    `PawnFamilies.kt`/`PlayfulPawnFamilies.kt` as a `GridPawnStyle`; dice in their own files as a `SwatchedDiceStyle`;
    backgrounds in their own files as a `PaletteBackground`, or a `TwinklingBackground` for one that moves), then a
    `StyleArt(swatch, style)` in the **same position** of the matching `listOf(...)` in `StyleCatalog.kt`
    (`BoardStyles`, `PawnStyles`, `DiceStyles`, `TableBackgrounds`). The catalogue joins by id and refuses a mismatch
    at load (`StyleCatalogTest`).
- **Board and pawns keep the players' colours readable**: a board changes the track, safe marks, surround, and
    texture through `seatTone`, never which colour a seat is; a pawn takes its player's colour and changes only shape
    and material. Every board family draws every player count (3 and 5-8's star boards, `drawYardShape`), and
    `BoardAndPawnArtTest` draws every board and pawn.
- **A die** draws faces 1-6 (a D20 too); one that tumbles itself takes `LocalDieTumbleMillis`. A font face needs a
    coverage test like `D20FontCoverageTest`.
- **Colours** are literals beside the entry in `StyleCatalog.kt` (only Classic's are named in `Color.kt`).
- **Heavy art is painted once** and cached (`STYLE_ART.md`, "Heavy art"): nothing a roll or a move redraws.

## 4. Motion (`UI.md`, "Reduced motion")

- Moving decoration names its group (`MotionGroup.decoration`: Die or Background), reads `ambientMotion(group)`, and
    runs at its pace (`LocalFramePaces.current.of(group)`), in `rememberPacedLoop`/`PacedEffect`, not a plain
    `InfiniteTransition`.
- Off, it holds a still pose that reads as the style (no new art for it). It freezes with the idle screen by itself if
    it loops on the infinite frame. Nothing flashes more than three times a second.

## 5. Fonts, images, and licences

Anything bundled (a font, an image, a sound) needs its source and licence before the build passes
(`app/licensing/README.md`): an entry in `app/licensing/asset-sources.json`, a `libraries/<name>.json` for a
third-party source (its copyright notice as the `description` for OFL, MIT, BSD, ISC), and the licence text. Only
licences in `LicencePolicy` may ship. The die fonts (`ludo_d20.ttf`, `ludo_maths_*.otf`) are the pattern: each cut
down to what it draws and named `ludo_*`, with its entry in `asset-sources.json` saying how.

## 6. Measure, check, document

- **Frame cost**: run the `benchmark` skill's suite for the new style's id (`-Pbenchmark.only=<id>`), against the rest of
    its category; record it in `BENCHMARKS.md` if it moves or paints anything heavy.
- **Accessibility**: the Styles tile reads "Family, Colour"; the game speaks the board, pawns, and die the same in
    every style. Say so in the report.
- **Docs**: the family list and lock counts in `DESIGN.md`, "Table art"; anything a later change must know (secret
    unlocks, motion) where `STYLE_ART.md` says.
- **Finish**: delete scratch tests and debug colours (`grep` for `Color.Green`/`Magenta`), run the `test` skill's gate,
    send the debug APK once the look is agreed. Commit under `[Styles]`.
