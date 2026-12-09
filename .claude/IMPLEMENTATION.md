# LudoPlus: implementation plan

The phased plan that turned the DiceFive copy into LudoPlus. Read it before any gameplay or feature work. Keep each
phase's **Status** current, and tick items off in the same commit as the work. Finished phases keep only the decisions
that still bind and where the work lives; how each feature works now is in `DESIGN.md`.

Phases 0-5 built the 4-player classic game up to 1.0.0 (2026-11-18); 6-13 follow, in this order unless the maintainer
reorders them.

| Phase | What | Status |
| --- | --- | --- |
| 0 | Gut the dice game, rebrand the chrome | Done |
| 1 | The Ludo rules engine (pure, tested) | Done |
| 2 | The board and game screen | Done |
| 3 | CPU opponents | Done |
| 4 | Saving, Game Over, Statistics, and the Leaderboard | Done |
| 5 | Rules, tutorial, sound, and polish (to 1.0.0) | In progress |
| 6 | Achievements | Done |
| 7 | Styles | Done |
| 8 | 2-8 players | Done (one audit open) |
| 9 | Game modes and modifiers | Done |
| 10 | Google Play: Play Console, Play Games, and the store listing | In progress |
| 11 | In-app purchases and ads | In progress |
| 12 | Netplay over Nearby | Superseded by 13 |
| 13 | Online netplay: phones anywhere, replacing Nearby | In progress |

## Decisions (2026-11-16 unless dated)

- **Name.** LudoPlus ("Frustration", the working title, is a trademark: `CLAUDE.md`, "Banned words").
- **Releases.** VERSION 1.0.0 (2026-11-18): every push to `main` that changes what an app ships cuts a release.
    **VERSION is changed by the maintainer by hand, never Claude.**
- **Languages.** en-GB only for now; every string still goes through Compose resources.
- **Brand.** DiceFive's dark-only M3 tonal system, re-seeded: primary violet `#9C6BFF` (not a player colour, so it
    never reads as "your turn"), secondary navy `#1E2A4A`, tertiary ivory `#F1E4C3` (the board's cream tiles). Sora is
    the brand font.
- **Leaderboard** ranks **fastest wins**: fewest turns to bring every pawn home, per mode, more captures winning a tie.
- **Ads**: one banner in the play app, removable by purchase (2026-11-18; `ADS.md`).

## The classic rules (what Classic plays)

Ludo has no single official rulebook. These are the most common rules. Sources: [Wikipedia,
"Ludo"](https://en.wikipedia.org/wiki/Ludo), [rarepike.com](https://rarepike.com/ludo/articles/rules-for-beginners/),
and [groupgames101.com](https://groupgames101.com/ludo-game-rules). Common house rules are Phase 9's modifiers
(`DESIGN.md`, "Modifiers").

### The board

- A 15x15 cross. Each player has a coloured corner **yard** holding four pawns. Colours run red, green, yellow, and
    blue, clockwise. Player 1's yard is at the bottom left on every board (the maintainer, 2026-11-23).
- **The track** is 52 squares around the cross, shared by everyone. Each colour has a **start square** on the
    track, just outside its yard.
- **The home column** is 5 squares of the player's own colour, leading from the track into the centre. The centre
    triangle is **home**. Only that colour may enter its column, so pawns there are always safe.
- **Safe squares.** There are 8: the four start squares and four star squares, each 8 squares on from a start
    square. A pawn on a safe square can't be captured.
- A pawn's journey is 57 steps: 51 squares round the track from its start square, 5 up its home column, and 1 into
    home.

### Turns

- **Who starts.** Player 1 (the first on the setup page) always starts; play then goes clockwise. There is no roll
    to start (the maintainer, 2026-11-23). Saves still carry an empty `rollOff`, which 1.0.1 and older read.
- **A turn** is one roll of a single six-sided die, then one move of one pawn by exactly that many squares. The
    player chooses which pawn.
- **Leaving the yard.** Only a **6** brings a pawn out of the yard, onto its start square. That move uses the whole
    6.
- **A free pawn** (the maintainer, 2026-11-26, in every mode; the No Free Release house rule turns it off), so one
    player's early 6 isn't a head start on everyone left in their yards. The game's first pawn out of a yard starts a
    count of each player's own turns (`GameState.pityFrom`, `GameRules.pityRelease`). As a player's 5th turn since then
    ends, if they have never had a pawn out (none out now, and none ever sent back: `PlayerState.haveLeftYard`), one
    comes out free onto their start square before play passes on, making itself (`LudoEngine.pityMoves`, `Move.free`);
    they move it on their next turn (the maintainer, 2026-12-10; before, it came out as the 6th turn started). So
    never for the player who brought the first out, nor one who has had one out and lost it, and once at most. It
    captures as any pawn brought out does and earns no roll; while another player's blockade stands on the start
    square, it waits for a turn that ends without it. Each such player's yard counts the turns down (`UI_BOARD.md`, "The board").
- **Rolling a 6** gives another roll after the move. A 6 with no legal move passes the turn like any other roll
    (the maintainer, 2026-11-17), and a 6 that brings the player's last pawn home gives no roll.
- **A capture, or a pawn brought home,** also gives another roll (one, however many pawns are captured), but not the
    move that brings the player's last pawn home (Classic since 2026-11-17, for the tutorial). A roll earned this way
    doesn't break or add to a run of 6s; it is part of the same turn.
- **Three 6s in a row** end the turn: the third 6 isn't moved. Turning it off is a modifier.
- **No legal move** (say, everything in the yard and no 6): the turn passes.
- **A move with no choice makes itself** (the maintainer, 2026-11-23): with one choice for the roll (pawns on one
    square, by one die, are one choice), the game makes it for a person once the die has settled
    (`LudoEngine.automaticMove`), unless they make it first. With two dice, one pawn's moves by both dice are no choice
    either (the maintainer, 2026-12-01): it moves by the first die with a move, then the other. Not when it brings a
    pawn out of the yard with none on the board, nor when either die brings that owner's last pawn home: the player
    makes those. Never in the tutorial. The screen asks for no pick meanwhile ("Alex rolled 3."), and rings no pawn. On
    an online game the host makes it.
- **Exact roll home.** A pawn can't overshoot home. A roll too big for it can't move that pawn. If no other pawn can
    move, the turn passes.

### Landing

- **Capture.** A pawn that ends its move on a square holding an opponent's pawn, off a safe square, sends it back
    to its owner's yard. Two pawns of one colour can share a square off a safe square, and landing there captures both
    (Classic has no blockades; the maintainer, 2026-11-17).
- **Sharing.** Pawns of the same colour may share any square. Pawns of different colours may share a safe square.
- **Passing.** Pawns may pass over any pawn.

### Winning

- The first player to bring all four pawns home wins. By default the others play on for the remaining places; Settings'
    "Stop at first winner" ends the game there instead.

## Phase 0: Gut the dice game (done)

DiceFive's chrome, build, CI, sandbox, and Claude set-up were kept; its dice game was removed. Every removed feature
(saved games, Room records, achievements, styles, the tutorial, Play Games, progress files, purchases, the Baseline
Profile journey) has since come back from commit `5423b6c` (the renamed copy before the gut: `git show 5423b6c:<path>`)
and been made Ludo's. Spanish and Arabic were removed and wait for a languages phase.

## Phase 1: The Ludo rules engine (done)

Pure Kotlin in `model/` and `game/`, independent of board size, every rule a `GameRules` field (`GAME_MODES.md`).

- `BoardGeometry`: track length, start offsets, stars, home-column length. A pawn is stored as its progress from its
    start square (-1 in the yard, 56 home) and read as a `PawnPosition` (`Yard`, `Track(n)`, `HomeColumn(n)`, `Home`).
- `GameState` (immutable): players, current player, the run of 6s, `phase` (`AwaitingRoll`, `AwaitingMove`,
    `Finished`), finishing order, and `lastEvent` for the screen to show and say.
- `LudoEngine`: pure `applyRoll`, `applyDice`, `movesForDice`, `move`, and `roll` from an injected `Random`.
- Tests: `LudoEngineTest`, `BoardGeometryTest`, and `LudoEnginePropertyTest` (2,000 seeded random games).

## Phase 2: The board and game screen (done)

`UI_BOARD.md` describes the screen as built: `LudoBoard`, `BoardPieces`, `GameDie`, the player cards, `MoveLogPanel`,
`BoardSemantics` (TalkBack), capture feedback, and the leave-game confirmation.

## Phase 3: CPU opponents (done)

`CpuStrategy` per difficulty (`DESIGN.md`, "The CPU"), paced by `GamePacing`. `CpuTournamentTest` (1,000 two-player
games a pairing) requires each difficulty to beat the one below at least 55%: Medium beats Easy ~90%, Hard beats Medium
~57%, Hard beats Easy ~94%.

## Phase 4: Saving, Game Over, Statistics, and the Leaderboard (done)

Saved games (`data/game`), Game Over, Room records (`data/records`), the Leaderboard and Statistics (`ui/records`), and
"Stop at first winner": `DESIGN.md`, "Persistence" and "Leaderboard and Statistics".

## Phase 5: Rules, tutorial, sound, and polish (in progress)

Done: the Rules screen, the guided tutorial (`TUTORIAL.md`), sounds, store-asset scenes, the privacy policy, and
1.0.0. The Baseline Profile module, journey, benchmarks, and CI job are back (`emulator` skill, `BENCHMARKS.md`).

- [ ] Review the game screen in landscape with the maintainer (asked 2026-11-17).
- [ ] `PawnMoveBenchmark` on a phone: frameDurationCpuMs P90 under 16ms.

## Phase 6: Achievements (done)

The catalogue, its rules, and its counts are in `DESIGN.md`, "Achievements"; titles are 38 characters or less. A debug
build's game has a superuser mode setting the next roll, to check them. Unlocks are tested from the engine's events
(`AchievementTrackerTest`, `AchievementEngineTest`) and end to end through `GameViewModel` (`GameAchievementsTest`).
The catalogue awaits the maintainer's review.

## Phase 7: Styles (done)

Four categories: board, pawns, die, and background (`DESIGN.md`, "Table art"; art in `STYLE_ART.md`). Unlocks are tied
to achievements. A board shares its unlock with the die and background of its name. Token replaced Peg (2026-11-28) on
Peg's id (`peg_stained`), so players who picked the Peg keep it. New families are approved from renders.

## Phase 8: 2-8 players (done; one audit open)

Boards of their own for 3 and 5-8 players (`BoardGeometry.forPlayers`, `StarBoardLayout`); 2 players sit opposite on
the classic board; teams (`TeamMode`); player colours past four (`UI.md`, "Player colours"); per-count Leaderboards and
Statistics. One player on two colours was dropped.

- [ ] Audit each achievement for team games one by one (`GAME_MODES_AUDIT.md`, "Teams"): the win, the opponents, and
    Wooden Spoon are team-aware; the rest await review.

## Phase 9: Game modes and modifiers (done)

Modes are data on `GameMode`, never `if (mode == X)` (`GAME_MODES.md`); the modes and house rules are in `DESIGN.md`,
"Game modes" and "Modifiers". Decided with the maintainer: each mode has its own Leaderboard and
Statistics page; a game with any house rule stays off the Leaderboard and out of Statistics.
Mode and house-rule achievements are audited in `GAME_MODES_AUDIT.md`.

## Phase 10: Google Play (in progress)

Done: the Play Console account, upload key, CI secrets, and privacy policy (2026-11-23; `PUBLISHING.md`); the hi-res
icon, feature graphic, and promo video (`STORE_ASSETS.md`); progress files in the github app; the Play Games code
(`PLAY_GAMES.md`); and its Console project, achievements, and boards in draft, every id mapped (2026-11-27).

- [ ] Play Games Services: achievements, leaderboards, cloud save, and sign-in. Decided (2026-11-18, every mode from
    2026-11-26): a leaderboard for each built-in mode and player count 2-8, ranked as the mode's Leaderboard is (turns
    in a win, fewer better; Colour Rush's tiles held and Survival's tiles travelled, more better). Play ranks one
    number, so the captures tie-break doesn't carry.
    - [ ] The rest of the maintainer's steps (`PLAY_GAMES.md`, "Release"): the points reviewed, the privacy policy and
        data-safety form covering sign-in and cloud save (`PUBLISHING.md`), publishing, and sign-in checked on a Play
        install.
- [ ] Store listing, data-safety form, and content rating. Internal testing track, then production.

## Phase 11: In-app purchases and ads (in progress)

Built 2026-11-18: "Unlock all styles", "Remove ads", and both combined (`PURCHASES.md`; no further purchases, styles
stay earnable), and the AdMob banner behind Google's consent form (`ADS.md`).

- [ ] The Play Console products and licence testers.
- [ ] The maintainer's AdMob account, ad unit, consent message, and ids (`ADS.md`, "The maintainer's steps"), and a
    check on a phone.

## Phase 12: Netplay over Nearby (superseded)

Host-authoritative netplay with host-set seats, built over Nearby Connections (2026-11-18). Its sessions, protocol,
lobby, reconnect, and CPU stand-in carry over to Phase 13; Nearby itself was removed.

## Phase 13: Online netplay (in progress)

Phones anywhere play one game over the internet, joined by a code, on Firebase Realtime Database's free Spark plan, in
the play app only (the maintainer, 2026-12-01). The design and slices are in `NETPLAY.md`, "The online plan (Phase
13)".

- [x] Slice 1 (2026-12-01): a transport-neutral seam (`Netplay`), Nearby removed, the sessions tested over an in-memory
    relay.
- [x] Slice 2 (2026-12-03): the Firebase project (`NETPLAY.md`, "The maintainer's steps", parts A and B), and the
    play flavour's Firebase libraries (`RelayFirebase`), configured from repository variables; the APK +1.12 MB, the
    licence guard passed.
- [x] Slice 3 (2026-12-01): the security rules in the repo, tested on the Firebase emulator; the join code and its
    claiming.
- [x] Slice 4 (2026-12-03): the relay transport (`RelayNetplay`): rooms, inboxes, presence, and rejoining as the same
    uid, tested on the Firebase emulator (`.github/scripts/test_relay.sh`); not in the app until slices 5 and 6.
- [x] Slice 5 (2026-12-03): hosting and joining on screen: the lobby's code (spoken character by character) and Share
    Code, and every failure said plainly, with the code kept to try again.
- [x] Slice 6 (2026-12-03): mobile networks: time limits (never a hang, at Spark's cap too), the host dropping and
    coming back (its guests waiting, untimed), rooms tidied away at launch; and the relay in the play app.
- [x] Slice 7 (2026-12-03): privacy policy, data-safety draft, About's privacy note, `README.md`, and the store
    description (the form itself is the maintainer's, part D).
- [ ] Slice 8: checked on phones on different networks (one on mobile data), from the internal testing track.
