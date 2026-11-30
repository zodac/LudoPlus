# LudoPlus: netplay

**Phase 13 from 2026-12-01: online play replaces Nearby.** Phones anywhere play one game together through a relay
(Firebase Realtime Database), joined by a short code. Nearby (Phase 12, below until slice 1 removes it) was never
released to players: the play app isn't on the store yet, and the github app never had it. This file is the plan and
the one source on the subject. Commits go under `[Netplay]`.

## Decisions

- **Online replaces Nearby** (the maintainer, 2026-12-01). One way to play across phones: a room under a join code,
    over the internet. Phones in the same room use a code too. Nearby's code, its permissions (Bluetooth, nearby Wi-Fi,
    and location), and `play-services-nearby` go. The stored id `NEARBY` stays (`PlayerType`), as stored ids do.
- **The relay: Firebase Realtime Database on the free Spark plan** (the maintainer, 2026-12-01). Nothing runs on a
    server of ours, and Spark never bills: at a limit it stops serving. Anonymous sign-in, out of sight, and App Check.
- **The play app only**: the github app stays off the network (`CLAUDE.md`, "Aims").
- Carried over from Nearby (2026-11-18), unchanged:
    - **Seats: the host sets them**, on its New Game form, with the seat type **Online player** (was Nearby player):
        an open seat a joining phone takes, one each. The host's other seats are people passing its phone, or CPUs.
    - **Rules: anything the host picks**: every mode, house rule, custom mode, team setting, and player count.
    - **Counting: each phone, its own seat.** Every phone records its own player's result (Leaderboard, Statistics)
        and earns its own achievements; the host records its seats as now. A game with house rules or teams stays off
        the Leaderboard, and so on.

## Design

- **The host is the authority.** It runs the game as now (its `GameViewModel`): it rolls, applies every action, and
    sends the whole game to every phone after each change. A joining phone (a **guest**) never runs the engine: it shows
    the game it was sent, and sends the host its player's roll or move, which the host checks as it checks a tap.
- **The protocol** (`netplay/NetMessage.kt`): small JSON messages, each with a type, over Nearby's byte payloads.
    The host's game is sent as `SavedGameJson`, the format that already round-trips every state.
    - Guest to host: `Hello` (protocol version, the player's name and colour, and, coming back, its seat's token),
        `Roll`, `Move` (pawn, owner, die, and once it has landed on a Swap, whose pawn to swap with), `Leave`.
    - Host to guest: `Welcome` (the seat it took, and the token that takes it back) or `Refused` (full, started,
        another version), `Lobby` (the seats and who has taken them), `Game` (the whole game, numbered), `Ended`.
    - A version mismatch is refused at `Hello`, with "update the app". Version 3 (2026-11-25): a Swap's landing and its pick
        are two moves, Call Ups are banked, and Colour Rush's stars are claimed.
- **Sessions** (`HostSession`, `GuestSession`): the lobby and the game's messages as pure state machines over a
    `NetLink` (send, receive, connected): tested without radios.
- **The transport seam** (`netplay/Nearby.kt`): advertise, discover, connect, accept, send, receive, disconnect;
    `NearbyConnections` in the play flavour (`Strategy.P2P_STAR`: the host the star's centre), `NoNearby`
    elsewhere. Its permissions (Bluetooth and nearby Wi-Fi, and location up to Android 12) are asked for when the player
    first hosts or joins, never at launch.
- **The device's own seat** is no longer always seat 1 in a Nearby game: what records and achievements count as "this
    device's" is the seat the game names (`StartedGame.guestSeat`), 0 everywhere else.

## Phase 12: Nearby (removed in Phase 13, slice 1)

1. **Done** (2026-11-18): the protocol and the sessions, pure and tested (`NetplaySessionsTest`).
2. **Built** (2026-11-18; untested on phones): the transport (`NearbyConnections`, its permissions asked for as the
    lobby or join page opens) and the lobby: New Game's type chip cycles Player, CPU, Nearby (where Nearby is
    available); Start with a Nearby seat opens the lobby (`PLAY_LOBBY`), whose Start is enabled once every Nearby seat is
    taken; "Join a game nearby" under New Game's Start opens the join page (`JOIN_GRAPH`), listing the games found.
3. **Built** (2026-11-18; untested on phones): the game over the link (`NetplayGameTest`). The host's `GameViewModel`
    sends the game after every change and takes a guest's roll or move only for its own seat on its turn; its own taps
    don't play a Nearby seat (`StartedGame.currentIsCpu` covers them); a guest that leaves is played by the CPU, and a
    hosted game continued later has the CPU in every Nearby seat. The guest's `GameViewModel` shows the host's game at
    its own seat (`StartedGame.guestSeat`), sends its roll and move, saves nothing, and records and earns for its own
    seat alone (`AchievementTracker(mySeat)`, `AchievementEngine.atGameStart(mySeat)`, `GameRecordRepository.recordGame`).
    A finished game can now be sent (`SavedGameJson`'s `finished` flag), never continued.
    The `GameViewModel` keeps hosting in `NearbyHosting` (the lobby, guests' actions, turn timeouts, away seats) and
    joining in `NearbyJoining` (the link, rolls and moves sent, reconnecting); each reaches the game only through it.
4. **Built** (2026-11-18; untested on phones): reconnecting, turn timeouts, and the CPU stepping in.
    - A guest that sends `Leave` is gone for good: the CPU takes its seat (`PlayerType.AI`) and its token is forgotten.
    - A guest whose link drops in the game is **away** (`HostSession.away`): its seat stays Nearby, the CPU plays it,
        and the host is findable again (`Hosting.setFindable`) while any seat is away. The guest
        (`GuestState.Reconnecting`, the board still up) looks for a game under its host's name for `RECONNECT_MILLIS`
        (2 minutes on screen) and says `Hello` with its token over the new link; the host gives the seat back with
        `Welcome` and the latest `Game`. A token's seat is taken back even from a link the host hasn't yet seen drop.
        Not found in time, or refused, it's `Lost`. A link lost in the lobby, or after the game, is lost for good.
    - **Turn timeout**: on the host, a guest has `GUEST_TURN_MILLIS` (60 s, while the host's game is on screen) for each
        roll and move; one it doesn't make, the CPU makes, and the rest of that turn. A roll or move from the guest
        takes the turn back. `TURN_WARNING_MILLIS` (15 s) before the end, the host sends that guest `TurnEnding`
        (2026-11-23): its board says "Your turn is nearly up: play now, or the CPU will." and its phone buzzes, until
        the next game it's sent. An older guest reads the message as nothing, so the protocol's version stays 1.
    - **Reconnecting to the right host**: a host refuses a `Hello` carrying a token it never gave (`STARTED`), in the
        lobby too; a guest coming back that's refused, or welcomed under another token (an older host of the same
        name seating it afresh), stays `Reconnecting`, drops that link, and tries the next game of its host's name,
        never again the one that refused it, until `RECONNECT_MILLIS` runs out (2026-11-23).
    - The board says so in a line over the players (a polite live region): the guest's "Reconnecting to the host...",
        "Lost the host's phone.", or "The host ended the game."; the host's "Jo dropped out: the CPU plays for now"
        (or how many did) (`NetplayNoticeTest`).
5. **Done but the phones** (2026-11-18): the privacy policy (section 4a, a dropped phone's rejoining too), the
    data-safety draft (`PUBLISHING.md`, "Data safety": nothing collected, as the phones talk directly), `CLAUDE.md`'s
    aims, and `README.md` and the store description (`assets/full-description.txt`). Left for the maintainer: the check
    on two phones, which needs a Play-signed build from an internal testing track (`PLAY_GAMES.md`, "Testing"), so a
    Play Console project first, and the data-safety form itself.

**Playing again** (2026-11-23): the host's Game Over Play Again starts the next game with each guest in its seat, as
named in the lobby, the CPU in a seat whose guest left, and sends it at once. A guest's Game Over has no Play Again:
while it's linked, a line says "If the host plays again, the new game starts here.", and the host's next game (a new
id) replaces the finished one there, set up afresh for its own seat's achievements and records.

Known gap: a host that leaves ends the session for everyone (each guest sees "The host ended the game").

## The online plan (Phase 13)

Each slice ends with a build that compiles, passes the gate, and, from slice 4, plays. Slices 1 and 3 need nothing
from the maintainer; slice 2 needs the Firebase project.

### The relay's shape

- **Rooms.** `rooms/{code}`, under a 6-character join code from an alphabet with no look-alikes (no 0/O, 1/I/L):
    about 700 million codes. The host claims a code in a transaction, retrying on a clash. There's no matchmaking and
    no list of rooms: players meet only people they gave the code to, so nothing needs moderating.

    ```text
    rooms/{code}/meta              host uid, host name, protocol, created (server time)
    rooms/{code}/hostOnline        true; false by the host's on-disconnect write
    rooms/{code}/guests/{uid}      online: true; false by that guest's on-disconnect write
    rooms/{code}/to/{uid}/{push}   host to guest: a NetCodec message (Welcome, Lobby, Game, TurnEnding, Ended, ...)
    rooms/{code}/from/{uid}/{push} guest to host: a NetCodec message (Hello, Roll, Move, Leave)
    hosts/{uid}                    the code of the room this host has open, for tidying it away
    ```

- **Each side reads, then removes, its own inbox.** That keeps the seam's `send(endpoint, bytes)` exactly: a guest's
    endpoint is its anonymous uid. Messages are the protocol's JSON as strings; a `Game` is a few KB without its log.
- **Security rules** (`firebase/database.rules.json`, in the repo, tested): signed-in only; no reading `rooms` as a
    list; only the room's host writes `meta`, `hostOnline`, and `to`; a guest writes only its own `from/{uid}` and
    `guests/{uid}`, and reads only its own `to/{uid}`; a message is a string under a size cap; a room older than a day
    takes no writes.
- **Presence.** `.info/connected` and on-disconnect writes: a guest's `online: false` is the seam's `Disconnected`, and
    `HostSession` marks the seat away as it does now. The host's `hostOnline: false` tells guests the host has dropped.
- **Connections only in a game.** The database is offline (`goOffline`) except while hosting, joining, or playing
    online, with no disk cache, so the app holds no connection otherwise and the 100-connection cap counts only games.

### Slices

1. **A transport-neutral seam, Nearby removed** (pure; no Firebase yet).
    - `netplay/Nearby.kt` becomes `netplay/Netplay.kt`: `host(name)` gives a `Hosting` with its room `code`,
        `join(code, name)` a `Joining`; discovery, `FoundGame`, `setFindable`, and `requestPermissions` go. `LinkEvent`
        stays, its endpoint the guest's id. `NoNetplay` for previews, tests, and the github app.
    - `NearbyHosting`/`NearbyJoining` become `NetHosting`/`NetJoining`; `PlayerType.NEARBY` becomes `ONLINE`, its id
        `"NEARBY"` kept; `JOIN_GRAPH` finds by code. The guest's reconnect looks up its room by code, not by host name.
    - Removed: `NearbyConnections.kt`, the play manifest's Nearby permissions, `play-services-nearby` and its licence
        record. `Distribution.kt` provides `NoNetplay` until slice 4.
    - An `InMemoryRelay` in `commonTest` with the relay's semantics (inboxes, presence, a dropped link) runs
        `NetplaySessionsTest` and `NetplayGameTest` through the new seam.
    - Player text: "Nearby player" becomes "Online player", "Join a game nearby" becomes "Join with a code", the
        permission texts go (`I18N.md`). Each change keeps its spoken text asserted word for word.
2. **The Firebase project and the build.**
    - The maintainer's steps: a Firebase project on Spark, linked to the Play Console's Google Cloud project; the play
        app registered (`net.zodac.ludoplus`); anonymous sign-in on; the Realtime Database in one region
        (`europe-west1`); App Check with Play Integrity, and the debug provider's token for debug builds. Check Spark's
        current limits first (2026-11-18: 100 connections at once, 1 GB stored, 10 GB downloaded a month).
    - The code: the Firebase BoM, `firebase-database`, `firebase-auth`, and `firebase-appcheck-playintegrity` in the
        play flavour only. `FirebaseOptions` built from `BuildConfig` fields fed by repository variables (as
        `PLAY_LICENCE_KEY` is), not the google-services plugin, so the github flavour stays untouched. Empty values: no online play, its
        buttons hidden, as before the Console ids.
    - The APK's growth measured (play app), and the licence guard passed.
3. **Rooms and their rules, tested.** `firebase/database.rules.json` and tests of it on the Firebase emulator
    (`firebase-tools` through `npx`, in docker), in CI's `lint.yml` or a job of its own. The join code's alphabet,
    generation, and claiming transaction, as pure code with tests.
4. **The relay transport** (`netplay/RelayNetplay.kt`, play flavour): the seam over the database, presence as link
    events, inboxes read and removed, `goOffline` when the session closes. The anonymous uid survives a restart, so a
    dropped guest rejoins its room by code and token as it did over Nearby.
5. **Hosting and joining on screen** (`render` first, then the APK).
    - New Game's type chip cycles Player, CPU, Online. The lobby shows the code large, with a Share button (the system
        share sheet, through `PlatformServices`); TalkBack reads the code character by character.
    - "Join with a code": a 6-character field, upper-cased as it's typed, refusing characters the alphabet leaves
        out, and Join. Errors said plainly: no such game, game full, already started, update the app, no internet, online
        play busy.
    - The accessibility checklist (`UI.md`) for every new element.
6. **Mobile networks.**
    - Every connect and join has a time limit (10 s): at Spark's cap, or with no internet, it fails with a message,
        never a hang.
    - **The host drops and comes back** (new, closing Nearby's known gap): guests see "Waiting for the host..." for
        `RECONNECT_MILLIS`, the game frozen; the host's link back resumes the room. Only the host's Leave, or the time
        running out, ends it. Protocol version 4 if this needs a message.
    - Rooms tidied away: the host removes its room when the game ends or it leaves, and on each launch removes the
        room `hosts/{uid}` names (an app killed mid-game). The rules' one-day limit covers the rest; Spark has no
        Cloud Functions.
    - Turn timeouts, the CPU stepping in, Play Again, and rejoining by token, checked over the relay.
7. **Privacy and the listing.** The privacy policy's section 4a rewritten (game data and player names pass through
    Google's servers under an anonymous id, deleted with the room), the data-safety draft (`PUBLISHING.md`),
    `CLAUDE.md`'s aims (the play app's network use), `README.md`, and `assets/full-description.txt`.
8. **On phones** (the maintainer; Play Integrity needs a Play-signed build from the internal testing track): two
    phones on different networks, one on mobile data; a game of three phones and a CPU; a guest dropping and
    rejoining; the host dropping and coming back; Play Again.

### The maintainer's steps

Everything outside the repo, in the order the slices need it. Part A is all slice 2 waits on; the rest comes when its
slice lands.

**A. Before slice 2: the Firebase project** (checked against Firebase's docs, 2026-12-01). About 30 minutes.

1. **Check the Cloud project linked to Play Games has no billing.** Firebase shares its Cloud project's billing: on a
    project with a billing account, Firebase is on Blaze (pay as you go), not Spark.
    - Find the project: [Play Console](https://play.google.com/console) > LudoPlus > Grow users > Play Games
        Services > Setup and management > Configuration: the linked Cloud project's name.
    - [Cloud console > Billing > My projects](https://console.cloud.google.com/billing/projects): find that project.
        "Billing is disabled" (or not listed): use it, so Play Integrity and Play Games share one project. A billing
        account: in step 2, make a new project instead.
    - You must be the project's **Owner** yourself, not through a group: Play Console's link in step 6 requires it.

   Checked (the maintainer, 2026-12-01): billing is disabled, so Firebase goes on the Play Games Cloud project.
2. **Create the Firebase project** at the [Firebase console](https://console.firebase.google.com/):
    - On the Cloud project from step 1: Create a new Firebase project, then, at the bottom of the page, **Add Firebase
        to Google Cloud project**, pick it, **Open project**, accept the terms, and **Continue**.
    - Or a new one: Create a new Firebase project, name `LudoPlus`; the **Edit** icon by the project ID sets it
        (`ludoplus`, or `ludoplus-<something>` if taken). It can't be changed later.
    - AI assistance (Gemini in Firebase): off. **Google Analytics: off.**
    - **Add Firebase** (or **Create project**). The plan shown at the bottom left must say **Spark**.
3. **Project settings** (the cog by Project Overview > Project settings):
    - General: **Public-facing name** `LudoPlus`, **Support email** yours.
    - Privacy, if the tab is there: the **Data Processing and Security Terms**, accepted, and the privacy contacts.
        The privacy policy names Google as a processor of the room data.
4. **Register the Android app**: Project Overview > **Add app** > the **Android** icon.
    - **Android package name**: `net.zodac.ludoplus`, exactly; it can't be changed later.
    - **App nickname**: `LudoPlus (play)`. Leave **Debug signing certificate SHA-1** empty.
    - **Register app**. Skip the "Add Firebase SDK" step (**Next**, **Next**, **Continue to console**): the code
        comes in slice 2, without the google-services plugin.
    - Not the github app (`net.zodac.ludoplus.github`), which has no online play.
5. **Anonymous sign-in**: Security > [Authentication](https://console.firebase.google.com/project/_/authentication)
    > **Get started** > **Sign-in method** > **Anonymous** > **Enable** > **Save**. Nothing else on.
    - Don't upgrade to "Firebase Authentication with Identity Platform" if offered: it adds a 50,000 monthly-user cap
        on Spark. Its only gain here, deleting anonymous accounts after 30 days, isn't needed: an account holds nothing.
6. **Link the Cloud project for Play Integrity**: [Play Console](https://play.google.com/console) > LudoPlus > Test and
    release > **App integrity** > Play Integrity API > **Link Cloud project**: the Firebase project from step 2.
    - On the same page's **App signing** tab, copy the **SHA-256** of the **App signing key certificate**.
7. **The Realtime Database**: Databases & Storage >
    [Realtime Database](https://console.firebase.google.com/project/_/database) > **Create database**.
    - **Location**: **Belgium (`europe-west1`)** for players in the UK and Europe. The others are the US
        (`us-central1`) and Singapore (`asia-southeast1`). It can't be moved later.
    - **Start in locked mode**: no phone reads or writes anything until slice 3's rules are published.
    - **Enable** (or **Done**). The URL at the top of the Data tab is the database URL:
        `https://<project-id>-default-rtdb.europe-west1.firebasedatabase.app`.
8. **App Check**: Security > [App Check](https://console.firebase.google.com/project/_/appcheck) > **Get started** if
    asked > **Apps** tab > the Android app > **Play Integrity**.
    - **SHA-256 certificate fingerprint**: step 6's app signing key. Add Google's key that the alpha track's installs
        are signed with too, if its SHA-256 differs (`PLAY_GAMES.md`, "Play Console", has its SHA-1;
        `apksigner verify --print-certs` on an alpha-track install gives the SHA-256). Not the upload key or the debug
        key: Play Integrity vouches only for installs from Play.
    - Token time to live: leave at 1 hour.
    - Advanced settings, if shown: **Exclusively on Google Play**: `PLAY_RECOGNIZED` required, `LICENSED` required,
        no device integrity check.
    - **Save**.
9. **Enforce App Check**: App Check > **APIs** tab > **Realtime Database** > **Enforce** > confirm, then the same for
    **Authentication**. No released app uses either yet, so nothing breaks; enforcement takes up to 15 minutes.
10. **Leave everything else off**: Crashlytics, Performance, Messaging, Remote Config, In-App Messaging, and
    Analytics. Each is a library, a data-safety answer, and a privacy-policy line.
11. **The config values**: Project settings > General > Your apps > `LudoPlus (play)` > **google-services.json**
    (download it after step 7, or it lacks the database URL). **Don't commit it.** Copy four values from it:

    | Value in `google-services.json` | Repository variable |
    | --- | --- |
    | `client[0].client_info.mobilesdk_app_id` (`1:<number>:android:<hex>`) | `FIREBASE_APP_ID` |
    | `client[0].api_key[0].current_key` (`AIza…`) | `FIREBASE_API_KEY` |
    | `project_info.project_id` | `FIREBASE_PROJECT_ID` |
    | `project_info.firebase_url` (`https://…firebasedatabase.app`) | `FIREBASE_DATABASE_URL` |

12. **GitHub**: [the repo's Actions variables](https://github.com/zodac/LudoPlus/settings/variables/actions) >
    **New repository variable**, once for each of the four, beside `PLAY_LICENCE_KEY` and `ADMOB_BANNER_ID`.
    Variables, not secrets: they ship inside the APK, and the rules and App Check guard the database.
13. **Local builds**: the sandbox's debug builds read the same four from the environment. In the **host's** shell
    profile (an environment variable overrides `sandbox.conf` each launch; `sandbox.conf` itself is committed):
    `export SANDBOX_ENV="FIREBASE_APP_ID=… FIREBASE_API_KEY=… FIREBASE_PROJECT_ID=… FIREBASE_DATABASE_URL=…"`.
    Restart the sandbox to pick it up.

**B. When slice 3 lands: the rules.** Paste `firebase/database.rules.json` into Databases & Storage > Realtime Database >
**Rules** and **Publish**, and again whenever the file changes (the slice's commit says so). Until then the database stays locked.

**C. When slice 4 first runs on a phone or the emulator: App Check's debug token.** A debug build uses App Check's
debug provider, and logs `Enter this debug secret into the allow list in the Firebase Console…` with a token once
per install. Add it under Security > App Check > **Apps** > the app's overflow menu (⋮) >
**Manage debug tokens**. Clearing the app's data makes a
new one. A debug token gets past App Check, so it never goes in the repo, a commit, or an issue.

**D. When slice 7 lands: the store.** Publish the updated privacy policy (`docs/privacy-policy.md`), then update
Play Console's data-safety form from `PUBLISHING.md`'s draft. Nearby's permissions are gone from the manifest, so
nothing new is declared in App content.

**E. Slice 8: phones.** Two or three testers on the internal testing track, installing from Play (Play Integrity
fails for a sideloaded APK). One phone on mobile data, another on a different Wi-Fi. The checks are slice 8's list.

**F. Once it's live.**

- Databases & Storage > Realtime Database > **Usage**: connections at once, against the cap of 100, weekly at first. Spark sends no alerts.
- Optionally, after slice 8 passes, tighten the API key (Cloud console > APIs & Services > Credentials, the
    `Android key (auto created by Firebase)`): restrict it to Android apps by package and SHA-1 (`PLAY_GAMES.md`'s
    three keys, plus the debug key's `43:B7:0B:ED:26:60:EF:A6:78:08:D7:20:80:03:A6:C4:6B:CE:BB:36` for local
    builds), then check a game on the internal track again. A wrong restriction breaks sign-in.

### Risks

- **Spark's 100 connections** bind first: about 50 two-player games at once. Past that, Blaze (pay as you go,
    200,000 connections) is a console switch, with a budget alert; nothing in the design depends on Spark.
- **Code guessing.** Rules forbid listing rooms, and a full or started room refuses a `Hello`; a stranger who guesses
    a lobby's code could take a seat, which the host sees by name before Start.
- **Latency.** A guest's roll goes to the host and back as a `Game`: two hops through the database, a few hundred ms.
