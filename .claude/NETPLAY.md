# LudoPlus: netplay

**Phase 13 from 2026-12-01: online play replaces Nearby.** Phones anywhere play one game together through a relay
(Firebase Realtime Database), joined by a short code. Nearby (Phase 12, built 2026-11-18 over Nearby Connections,
removed 2026-12-01 by slice 1; `git log --grep Nearby`) was never released to players; its protocol, sessions, CPU
stand-ins, turn timeouts, and Play Again carry on over the relay. This file is the plan and the one source on the
subject. Commits go under `[Netplay]`.

## Decisions

- **Online replaces Nearby** (the maintainer, 2026-12-01). One way to play across phones: a room under a join code,
    over the internet. Phones in the same room use a code too. Nearby's code, its permissions (Bluetooth, nearby Wi-Fi,
    and location), and `play-services-nearby` go. The stored id `NEARBY` stays (`PlayerType`), as stored ids do.
- **The relay: Firebase Realtime Database on the free Spark plan** (the maintainer, 2026-12-01). Nothing runs on a
    server of ours, and Spark never bills: at a limit it stops serving. Anonymous sign-in, out of sight, and App Check.
    - **Not Play Games sign-in** (weighed and declined, the maintainer, 2026-12-03): a Play Games-linked Firebase
        account would bring Play's account-deletion rule (in-app and on the web), a linked user id in the data-safety
        form, and no online play from debug builds, for no gain while rooms are private under a code. Firebase can link
        Play Games to an anonymous account later, keeping its uid, if nuisance players appear.
- **The play app only**: the github app stays off the network (`CLAUDE.md`, "Aims").
- Carried over from Nearby (2026-11-18), unchanged:
    - **Seats: the host sets them**, on its New Game form, with the seat type **Online player** (was Nearby player):
        an open seat a joining phone takes, one each. The host's other seats are people passing its phone, or CPUs.
    - **Rules: anything the host picks**: every mode, house rule, team setting, and player count.
    - **Counting: each phone, its own seat.** Every phone records its own player's result (Leaderboard, Statistics)
        and earns its own achievements; the host records its seats as now. A game with house rules or teams stays off
        the Leaderboard, and so on.

## Design

- **The host is the authority.** It runs the game as now (its `GameViewModel`): it rolls, applies every action, and
    sends the whole game to every phone after each change. A joining phone (a **guest**) never runs the engine: it shows
    the game it was sent, and sends the host its player's roll or move, which the host checks as it checks a tap.
- **The protocol** (`netplay/NetMessage.kt`): small JSON messages, each with a type, sent as the transport's bytes.
    The host's game is sent as `SavedGameJson`, the format that already round-trips every state.
    - Guest to host: `Hello` (protocol version, the player's name and colour, and, coming back, its seat's token),
        `Roll`, `Move` (pawn, owner, die, and once it has landed on a Swap, whose pawn to swap with), `Leave`.
    - Host to guest: `Welcome` (the seat it took, and the token that takes it back) or `Refused` (full, started,
        another version), `Lobby` (the seats and who has taken them), `Game` (the whole game, numbered), `Ended`.
    - A version mismatch is refused at `Hello`, with "update the app". Version 3 (2026-11-25): a Swap's landing and its pick
        are two moves, Call Ups are banked, and Colour Rush's stars are claimed. Version 4 (2026-12-07): Out on a 1 and
        Three Tries removed, and Free Start brings a pawn out at any time. Version 5 (2026-12-10): Free Start starts every
        pawn on its start square instead. Version 6 (2026-12-11): `Game` carries the seats away. Each so an older host's
        game isn't read under other rules.
- **Sessions** (`HostSession`, `GuestSession`): the lobby and the game's messages as pure state machines over a link
    (send, receive, connected): tested without a network.
- **The transport seam** (`netplay/Netplay.kt`, from slice 1): `host(name)` opens a room and gives a `Hosting`, whose
    `code` is the room's join code once it has one; `join(code, name)` gives a `Joining`. `LinkEvent`s (connected,
    received, disconnected) name the other side by its id: a guest's (the relay's anonymous uid) on the host, the host's on
    a guest. A link never made is a disconnect with no connect before it, carrying its `LinkFailure` (`NO_ROOM`,
    `OFFLINE`, or `BUSY`: the relay out of reach though the phone is online), and a room never opened is the
    `Hosting`'s `failure` (from slice 5). Callbacks come on the main thread,
    never inside the call that set them off. `NoNetplay` for previews, tests, and the github app, and in the play app
    until slices 5 and 6; `InMemoryRelay` (`commonTest`) for the tests, with the relay's rooms, inboxes, and presence.
- **The join code** (`JoinCode`): 6 characters from 30 (no 0/O, 1/I/L, or U): about 729 million codes. The join page
    upper-cases what's typed and drops what the alphabet leaves out.
- **The device's own seat** is no longer always seat 1 in an online game: what records and achievements count as "this
    device's" is the seat the game names (`StartedGame.guestSeat`), 0 everywhere else.
- **A guest coming back** joins its room again by code (its uid unchanged) and says `Hello` with its seat's token; a
    failed link is tried again every `REJOIN_RETRY_MILLIS` (3 s) for `RECONNECT_MILLIS` (5 minutes on screen). A host
    that refuses it, or seats it afresh, has given its seat up: it's `Lost`. The host's resent last game, under the number
    the guest already has, ends its reconnecting. A room gone ends the reconnecting at once; a host away (its own
    connection dropped) is waited for (slice 6).
- **A seat is its phone's** (the maintainer, 2026-12-11): the phone that took it gets it back, by its uid (the relay's
    endpoint, which the rules tie to its anonymous account) or its token, and no other phone ever does, whatever name it
    gives. A guest that leaves (back to the menu) or whose app is killed is away, the CPU playing its seat, until it
    joins again by code or by the menu's Continue, under its name in the game whatever name it now gives (the maintainer,
    2026-12-11: no player renamed mid-game; slice 9).
- **The host leaving is a player leaving** (the maintainer, 2026-12-11; host migration weighed and dropped as not worth
    its weight): its room stays, its guests waiting up to 5 minutes for it, and its Continue opens the room again, each
    phone back to its own seat. A guest whose host doesn't come back (or ended the game) can carry the game on offline,
    the CPU playing everyone else (slice 9).

## The online plan (Phase 13)

Each slice ends with a build that compiles, passes the gate, and, from slice 4, plays. Slices 1 and 3 need nothing
from the maintainer; slice 2 needs the Firebase project.

### The relay's shape

- **Rooms.** `rooms/{code}`, under a join code (`JoinCode`, "Design"). The host claims a code in a transaction,
    retrying on a clash. There's no matchmaking and no list of rooms: players meet only people they gave the code to,
    so nothing needs moderating.

    ```text
    rooms/{code}/meta              host uid, host name, protocol, created (server time)
    rooms/{code}/hostOnline        true; false by the host's on-disconnect write
    rooms/{code}/guests/{uid}      online: true; false by that guest's on-disconnect write
    rooms/{code}/to/{uid}/{push}   host to guest: a NetCodec message (Welcome, Lobby, Game, TurnEnding, Ended, ...)
    rooms/{code}/from/{uid}/{push} guest to host: a NetCodec message (Hello, Roll, Move, Leave)
    hosts/{uid}                    the code of the room this host has open or left, for tidying it away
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
    online (and the start of the game after one whose room was left, to remove it), with no disk cache, so the app holds no
    connection otherwise and the 100-connection cap counts only games.

### Slices

1. **Done** (2026-12-01): **a transport-neutral seam, Nearby removed** ("Design"): `Netplay`, `NetHosting`/`NetJoining`,
    `PlayerType.ONLINE` (id `"NEARBY"` kept), `NoNetplay` in the play app until slices 5 and 6, `InMemoryRelay` running
    `NetplaySessionsTest` and `NetplayGameTest`, the join code (`JoinCodeTest`), and "Online player" / "Join with a
    code" in place of Nearby's words. The privacy policy, `README.md`, and the store description still describe Nearby
    until slice 7.
2. **Done** (2026-12-03): **the Firebase project and the build.**
    - The maintainer's steps (part A, below): the project `ardent-cycle-515619-q1` on Spark, on the Play Games Cloud
        project; the play app registered (`net.zodac.ludoplus`); anonymous sign-in; the Realtime Database in
        Singapore (`asia-southeast1`), its rules published (part B); App Check with Play Integrity, enforced.
    - The code: the Firebase BoM, `firebase-database`, `firebase-auth`, and `firebase-appcheck-playintegrity` in the
        play flavour only (`netplay/RelayFirebase`, the only code that starts Firebase). `FirebaseOptions` built from
        `BuildConfig` fields fed by the `FIREBASE_*` repository variables (as `PLAY_LICENCE_KEY` is), not the
        google-services plugin, so the github flavour stays untouched; the release refuses to build the bundle
        without all four. Empty values: no online play (`RelayFirebase.available`), its buttons hidden. **The real
        values are in CI's play release only** (the maintainer, 2026-12-03): the sandbox's debug builds have none, so
        the relay is tried locally only against the Firebase emulator (`demo-ludoplus`), and against the real
        database only from the internal testing track.
    - Firebase never starts at launch: its `FirebaseInitProvider` is disabled (`RelayFirebaseTest`), and
        `RelayFirebase.start` puts the database offline at once.
    - **Cost: the play release APK 6.28 MB to 7.40 MB (+1.12 MB, unsigned, R8)**, measured with the relay's calls
        reachable. Database and App Check are 182 KB of it; Firebase Auth the rest, mostly reCAPTCHA (563 classes),
        which `FirebaseAuth` refers to directly, so it can't be left out. Google sign-in's libraries are (83 KB, and
        an exported sign-in activity). Kept by the maintainer (2026-12-03) over a hand-written sign-in through the
        Auth REST API (about +0.2 MB, but on Firebase's non-public auth interop, which a monthly update could break).
    - Licences: the Play Integrity API's terms and the Play Core SDK's, allowed for those libraries alone
        (`LicencePolicy`).
3. **Done** (2026-12-01): **rooms and their rules, tested.** `firebase/database.rules.json`, and its tests
    (`firebase/tests/rules.test.js`, node's test runner and `@firebase/rules-unit-testing`) on the Firebase emulator
    under the `demo-ludoplus` project id: `.github/scripts/test_database_rules.sh`, in docker, and CI's `lint.yml` on a
    change under `firebase/`. The join code's alphabet and generation (`JoinCode`, slice 1). The claim itself is a
    transaction on `rooms/{code}/meta`, which the rules refuse once the code is taken (tested): `RelayNetplay` draws
    another and tries again (slice 4). The test packages are pinned in `firebase/tests/`, and only updated by hand:
    "Updating the Firebase packages".
4. **Done** (2026-12-03): **the relay transport** (`netplay/RelayNetplay.kt`, play flavour): the seam over the
    database, as "The relay's shape" has it.
    - Hosting: signs in anonymously if it hasn't, takes away the room `hosts/{uid}` names (one left open), claims a code
        in a transaction (another drawn on a clash, up to `MAX_CLAIMS`, 5), and writes `hosts/{uid}` and `hostOnline`
        (false by its on-disconnect write). A guest whose `guests/{uid}/online` turns true is `Connected`, its
        `from/{uid}` read in key order and each message removed as it's read; false, or gone, is `Disconnected`.
        Closing removes the room and `hosts/{uid}`.
    - Joining: an invalid code, a room with no `meta`, or a host not online is a `Disconnected(code)` with no
        `Connected`. Otherwise the guest empties its own `to/{uid}` (what was sent before it last dropped), sets
        `online` true (false by its on-disconnect write), and is `Connected` to the host's uid. The room removed,
        `hostOnline` false, or its own connection dropped is `Disconnected(host)`, and that joining is over: the
        session joins again, as itself (the anonymous uid outlives a restart), to take its seat back by token.
    - A host whose connection drops tells its session each guest is `Disconnected`, and once back sets `hostOnline`
        again and links each guest still online. Guests seeing `hostOnline` false have dropped meanwhile.
    - The database is online from a session's start to its last write after it closes, then offline (`goOffline`);
        `RelayFirebase.start` leaves it offline.
    - **Not yet in the app**: `Distribution.netplay` stays `NoNetplay` until slices 5 and 6, so no release offers
        online play half-built.
    - Tests: `RelayNetplayTest` (`testPlay`) on the Firebase emulator (the database with the rules, and Auth), each phone
        a Firebase app of its own: rooms and clashes, messages both ways in order, leaving, the host closing, either
        side's connection dropping and the guest rejoining as itself, the database offline after, and a lobby through
        `HostSession` and `GuestSession`. Skipped without the emulator; `.github/scripts/test_relay.sh` runs it, as does
        the release workflow's Play test leg.
    - Firebase keeps the anonymous account in its own shared preferences: whether backups and device transfers carry
        it (`backup_rules.xml`, `data_extraction_rules.xml`, and `PlayFlavourTest`, which pins their lists) is
        slice 6's.
5. **Done** (2026-12-03, renders approved): **hosting and joining on screen** (`ui/netplay/NetplayScreens.kt`).
    - New Game's type chip cycles Local, CPU, Online (from slice 1).
    - The lobby, titled "Online", shows the code large under "Share the following code with other players so they can
        join the game." (no label of its own since 2026-12-04), with Share Code (`PlatformServices.shareText`, Android's
        share sheet: "Join my game of LudoPlus! Open New Game, choose Join with a code, and enter K7QM3X."). TalkBack:
        one stop, the code's characters one by one (a `VerbatimTtsAnnotation`), a polite live region. A room
        that can't be opened says why ("busy", "no internet", or Google Play couldn't check this phone) with Try Again.
    - "Join with a code": "Please enter the code for the game you wish to join.", then the field
        (`JoinCode.normalise`d as it's typed), "Your online display name", and Join. The name (2026-12-04) is kept apart from
        New Game's, so a player can be one name at home and another with strangers: the setting `online_name` (in the
        cloud save), saved as typed on Join, blank for "Player 1"; until a first join it offers New Game's first name
        (`GameViewModel.onlineName`, `joinOnline`). The colour is still New Game's first seat's. A host's own seat is
        under the same name, in the lobby and the games it starts (`openLobby`), unless another of its players has it,
        when New Game's first name stands. Each failure said plainly, as a
        polite live region: no game under the code (`GuestState.Failed`), full, already started, update the app, no
        internet, online play busy, Google Play couldn't check this phone. A join that's over (failed, refused, lost,
        or ended) brings the field back with its code, to try again (`GameViewModel.clearJoined`).
    - `RelayNetplay` tells offline from busy by Android's validated network (`hasInternet`, the play manifest's
        `ACCESS_NETWORK_STATE`).
    - **The project number** (2026-12-04): 1.4.0 could never host or join. App Check's Play Integrity provider asks
        for a verdict by `FirebaseOptions.gcmSenderId`, which `RelayFirebase` never set, so it failed on the phone
        ("Cannot parse null string") and sent a placeholder token that Auth and the database refused. The sender id is
        now the project number from `FIREBASE_APP_ID` (`1:<number>:android:…`); an app id without one gives no
        online play (`RelayFirebaseTest`).
    - **Busy is load alone** (2026-12-03, after 1.4.0's testers met "busy" with an idle relay): no answer in time, a
        network error, `UNAVAILABLE`, `DISCONNECTED`, `MAX_RETRIES`, sign-in's network failure or rate limit, or a read
        while the database was never connected. With no internet, any failure is "no internet". Anything else (the
        rules refusing, App Check rejecting the install, a bad token, a listener cancelled mid-game) is an error: the
        session ends with no failure shown, and a `RelayException` saying what failed, with whether App Check gives
        the install a token (its failure suppressed in it), is thrown on the main thread for the crash page and its
        Report on GitHub (`DESIGN.md`, "Errors"). Messages name no code or uid. `RelayFailuresTest` covers the
        sorting; `RelayNetplayTest` locks the emulator's rules to provoke refusals.
    - **App Check's first failure** (2026-12-04, a 1.4.1 guest's report said only `Too many attempts.`): once a token
        exchange fails, App Check's SDK refuses every request for hours (a day after a 400 or 404, until the process
        ends) with that message alone. Sign-in now waits for App Check's answer first, and `RelayNetplay` keeps the
        first failure since a token; a report without a token says the latest, then `First failure:` with that one
        (`Error returned from API. code: <HTTP code> body: <Firebase's reason>`), both suppressed in it.
    - **A phone App Check refuses** (2026-12-04): before signing in, every host and join asks App Check for a token.
        A refusal (`RelayNetplay.appCheckRefusal`: Play Integrity failing on the phone, by its code, or Firebase's
        exchange answering 400, 403, or 404) is `LinkFailure.UNVERIFIED`, not the crash page: "Google Play couldn't
        check this phone, so it can't play online…", and a guest reconnecting gives up at once. Why is logged under
        `LudoPlusNetplay` in plain words (`adb logcat -s LudoPlusNetplay`), with the first failure. App Check's load,
        or a failure it can't tell, goes on to sign in as before.
    - Tests: `NetplayScreensTest` (the spoken code, the share text, both lobby failures, a failed join kept for another
        try), `NetplayGameTest`, `NetplaySessionsTest`, and `RelayNetplayTest` (an unreachable relay, busy and offline).
6. **Done** (2026-12-03): **mobile networks, and online play in the play app.**
    - **Time limits**: opening a room or joining one gives up after `RelayNetplay.CONNECT_MILLIS` (10 s), as busy or
        no internet, never a hang (at Spark's cap too), the session released and the database offline. A room claimed
        after its host gave up is taken away again. A session's last writes hold the database online for 10 s at most.
    - **The host drops and comes back** (closing Nearby's known gap). The host's session isn't told its guests are gone:
        `Hosting.connected` is false, the board says "You've lost your connection: the others are waiting for you to
        come back.", and a guest's turn isn't timed (`NetHosting`). Guests see `hostOnline` false, drop, and show
        "Reconnecting to the host..." as for any lost link, each try refused as `HOST_AWAY` until the host is back; a
        new join sees "That game's host has lost its connection. Try again in a moment." Once back, each guest has
        `HOST_RETURN_GRACE_MILLIS` (10 s) to rejoin by token, with no CPU meanwhile; one that isn't back is gone, the
        CPU playing it. No new message: protocol version 3 then.
    - A guest whose room has gone (`NO_ROOM` while reconnecting: the host left, or the game ended) stops at its next
        try, not after `RECONNECT_MILLIS`.
    - **Rooms tidied away**: the host removes its room when the game ends, and as it hosts again. The room open is kept
        on the device (`PreferencesOpenRoom`, `netplay.xml`, left out of backups and transfers). Until slice 9 a room an
        app killed mid-game left was removed at launch; since, one left (or killed) mid-game stays for Continue, and is
        removed (`Netplay.tidy`) once a game is started here or the left one can't go online again. The rules' one-day
        limit covers the rest; Spark has no Cloud Functions.
    - **Backups carry Firebase's anonymous account** (Claude's call in slice 6, 2026-12-03, the maintainer's to overturn): the same player
        on a new phone, joining as before. Its file's name holds the app id, a build variable, so a rule couldn't name
        it anyway. Two phones from one backup share a uid, which matters only were both in the same game.
    - Over the relay (`RelayNetplayTest`, 18 tests then): the time limits, the host dropping (guests waiting, back within
        the grace or gone after it), tidying a room left, and a game whose guest drops and rejoins its seat by token. Turn
        timeouts, the CPU stepping in, and Play Again are the host's own (`NetHosting`), the same over any transport
        (`NetplayGameTest`).
    - **Online play in the play release**: `Distribution.netplay` gives the process's one `RelayNetplay` where
        `RelayFirebase.available` (`NoNetplay` in every debug build, which has no Firebase ids).
7. **Done** (2026-12-03): **privacy and the listing.**
    - The privacy policy's section 4a, "Playing Online": Firebase, the anonymous identifier, what's sent (the host's
        name in the room, the players' names and colours, and the moves), messages removed as read and rooms as games
        end (or at the next launch; one the app can't remove takes no writes after a day), who can see it (App Check
        with Play Integrity, a game found only by its code), and where (Singapore). Sections 1, 6, 7, and 8 to match.
    - About's privacy paragraph adds "An online game passes through Google's Firebase servers while it's played, and
        is removed when it ends." where the app plays online (`OnlineLinksTest`).
    - The data-safety draft (`PUBLISHING.md`): online games collected, through the developer's Firebase project.
    - `README.md` and `assets/full-description.txt`: "Play together online", joined with a six-character code.
        `CLAUDE.md`'s aims already named online games.
8. **On phones** (the maintainer; Play Integrity needs a Play-signed build from the internal testing track): two
    phones on different networks, one on mobile data; a game of three phones and a CPU; a guest dropping and
    rejoining; the host dropping and coming back; Play Again.
9. **Done** (2026-12-11): **leaving and coming back** (the maintainer's list, 2026-12-11).
    - The join page's name field is "Your online display name". An online game's title is its mode's after "Online" ("Online Classic", on the host
        and every guest); tapped, it shows "Game code: K7QM3X" in a tooltip (`TitleTooltip`), and TalkBack hears the code
        after the title, character by character, with the tap named "Show the game code". The log's last heading is
        "Start (game code K7QM3X)" while the game has a code (`GameViewModel.gameCode`).
    - Leaving: `Leave` no longer gives the seat to the CPU for good. The seat is away (`HostSession.away`) as for a drop,
        and the phone that had it comes back to it (`HostSession` keeps each seat's owner by endpoint), under the seat's
        name in the game, whatever name it now gives (`GuestAction.Back`). Play Again keeps an away seat Online, the CPU playing it. `Game` sends the
        seats away, so every phone's cards strike the name through with the CPU's icon (TalkBack: "left the game, the CPU
        is playing for them"), and every phone's log notes each leaving and return (`LogNote`, each phone's own, never
        saved or sent).
    - Continue: a guest's phone keeps the code it joined (`joined_game_code`, a device-only setting outside the cloud
        save) until the game ends (finished, ended by its host, refused, or gone) or a game is started or continued
        here; meanwhile the menu's Continue opens `Screen.JOIN_REJOIN`, which joins it again at once.
    - Everyone else gone: a hosted game with every Online seat away is paused (`NetHosting.paused`: nobody rolls or
        moves, CPU or host), noted in the log, with the board saying so; a guest back carries it on. After
        `NetHosting.ABANDON_MILLIS` (5 minutes, of the game on screen: nothing runs in the background) it stops being
        online: the Online seats become CPU players, the room is closed, and the log says so.
    - The host leaving (back to the menu, or its app killed) with its game under way: `Hosting.leave` keeps the room,
        `hostOnline` false, as a dropped connection does (`GameViewModel.leaveOnline`, `NetHosting.leave`; a finished
        game's room is closed). What opening it again takes, its code, seats, and each seat's token and phone
        (`HostedRoom`), is kept as it changes (`hosted_room`, a device-only setting) and forgotten as the room closes or
        another game starts here. Continue opens it again (`Netplay.host` with its code; `HostSession.resumed`): every
        Online seat away, the game paused, each phone back to its own seat by token or uid, and the 5 minutes as above.
        A room gone, another's, a day old, or out of reach is played on offline, the CPU in its Online seats, the log
        saying so (`LogNoteKind.OFFLINE`). No database rule changes: the host could always write `hostOnline`.
    - A guest whose host has left waits for it, reconnecting, for `RECONNECT_MILLIS` (now 5 minutes on screen), the
        board saying "The host has left. Waiting up to 5 minutes for them to come back..." (`GuestState.Reconnecting`
        `.hostAway`, once a try finds the host away). The host that left counts its games afresh, so a guest back takes
        the next game whatever its number. Once the host is gone for good (lost, or the game ended by its host) a
        filled "Keep Playing Offline" button under the notice carries the game on here (`GameViewModel.playOnOffline`):
        its seat a person, every other the CPU, saved, and Continue's like any other game. Its records and
        achievements are the guest's seat's (`StartedGame.mySeat`, saved as `mySeat` where it isn't 0). TalkBack: the
        notice as a polite live region, then "Keep Playing Offline, button".
    - Tests: `NetplaySessionsTest` (a seat by phone, never by name; away seats in `Game`; a session made again from its
        room; a guest finding its host away), `NetplayGameTest` (leaving and back, the name kept; the pause and its end;
        Continue's code kept and forgotten; a guest's away seats; the host leaving and Continue opening its room again,
        or playing on offline; a guest carrying the game on offline), `NetplayNoticeTest`, `OnlineGameTitleTest`,
        `RelayNetplayTest` (a room left and opened again; another's or one gone, refused), `SavedGameJsonTest`, and
        `GameRecordRepositoryTest`.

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

   Checked (the maintainer, 2026-12-01): billing is disabled, so Firebase was to go on the Play Games Cloud project.
   It ended up on a project of its own (number `535908324860`; Play Games' is `246505904027`, found 2026-12-04), so
   step 6 links that one too, and its Play Integrity API is enabled in its own Cloud console.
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
    release > **App integrity** > Play Integrity API > **Link Cloud project**: the Firebase project from step 2, by
    its number (Firebase > Project settings > General). Play Console offers only projects your account owns directly:
    add yourself as **Owner** in Firebase > Project settings > Users and permissions first if it isn't listed. Its
    **Play Integrity API** must be enabled in the Cloud console with that project selected.
    - On the same page's **App signing** tab, copy the **SHA-256** of the **App signing key certificate**.
    - **The device labels** (2026-12-11; the page is now under **Protected with Play** > Play Integrity API settings):
        **Responses** > **Device integrity** > turn on **`MEETS_BASIC_INTEGRITY`** and **`MEETS_STRONG_INTEGRITY`**.
        By default an app is sent only `MEETS_DEVICE_INTEGRITY` and `MEETS_VIRTUAL_INTEGRITY`, so a basic-only phone
        (an unlocked bootloader, rooted or not) gets an empty `deviceIntegrity`, Play Integrity leaves the app
        `UNEVALUATED`, and App Check answers `403: App attestation failed.` whatever step 8 says. The other responses
        (recent device activity, device attributes, Play Protect status, and app access risk) stay off.
7. **The Realtime Database**: Databases & Storage >
    [Realtime Database](https://console.firebase.google.com/project/_/database) > **Create database**.
    - **Location**: **Singapore (`asia-southeast1`)**, nearest the maintainer in New Zealand and the first players
        (the maintainer, 2026-12-03). The others are the US (`us-central1`) and Belgium (`europe-west1`). It can't be
        moved later.
    - **Start in locked mode**: no phone reads or writes anything until slice 3's rules are published.
    - **Enable** (or **Done**). The URL at the top of the Data tab is the database URL:
        `https://<project-id>-default-rtdb.asia-southeast1.firebasedatabase.app`.
8. **App Check**: Security > [App Check](https://console.firebase.google.com/project/_/appcheck) > **Get started** if
    asked > **Apps** tab > the Android app > **Play Integrity**.
    - **SHA-256 certificate fingerprint**: step 6's app signing key. Add Google's key that the alpha track's installs
        are signed with too, if its SHA-256 differs (`PLAY_GAMES.md`, "Play Console", has its SHA-1;
        `apksigner verify --print-certs` on an alpha-track install gives the SHA-256; 2026-12-03:
        `72:E6:09:4D:C2:69:4C:0F:CD:6C:2F:5E:26:CC:0D:31:40:45:FF:82:E6:A2:3D:D1:F9:19:10:26:79:57:C3:B5`, SHA-1
        `27:48:…:BF:CD`, `CN=Android, O=Google Inc.`, v3 signature only). Not the upload key or the debug
        key: Play Integrity vouches only for installs from Play.
    - Token time to live: leave at 1 hour.
    - The verdict requirements (the Play Integrity settings): **Minimum acceptable device integrity level**: **Don't
        explicitly check device integrity level**. A rooted tester's phone was refused every token on 1.4.1 while the
        host's got one (2026-12-04). The maintainer then also turned off **Require app integrity label
        `PLAY_RECOGNIZED`** and **Require account details label `LICENSED`**, so App Check takes any Play Integrity
        verdict that names the app, a sideloaded or modified copy's included. Turning those two back on keeps out copies
        not installed from Play.
    - **Rooted phones** (2026-12-11): that rooted phone (unlocked bootloader), installed from Play with the registered
        key and a correct clock, was still refused with all three off (`403: App attestation failed.`), as was a
        Genymotion emulator. LudoPlus's own verdict on it, decoded with `decodeIntegrityToken`, had an empty
        `deviceIntegrity` and `appRecognitionVerdict` and `appLicensingVerdict` `UNEVALUATED`, while a Play Integrity
        checker app on the same phone showed `MEETS_BASIC_INTEGRITY`: LudoPlus wasn't opted in to that label (step 6,
        "The device labels"). With it on, the phone plays online, App Check still enforced. A device that fails even
        basic integrity still gets no token; the emulator wasn't tried again.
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
13. **Not in local builds** (the maintainer, 2026-12-03): the four stay out of the sandbox and `SANDBOX_ENV`, so a
    debug build has no online play against the real database (slice 2, "Empty values").

**B. When slice 3 lands: the rules.** Paste `firebase/database.rules.json` into Databases & Storage > Realtime Database >
**Rules** and **Publish**, and again whenever the file changes (the slice's commit says so). Until then the database stays locked.

**C. App Check's debug token: not needed while debug builds have no config** (step 13). Should a debug build ever
point at the real database, it uses App Check's debug provider and logs `Enter this debug secret into the allow list
in the Firebase Console…` with a token once per install, added under Security > App Check > **Apps** > the app's
overflow menu (⋮) > **Manage debug tokens**. A debug token gets past App Check, so it never goes in the repo, a
commit, or an issue.

**D. When slice 7 lands: the store.** The push of slice 7 publishes the privacy policy (`pages.yml`, which dates it).
Before a release with online play goes beyond internal testing, update Play Console's data-safety form from
`PUBLISHING.md`'s draft (online games: Name, User IDs, In-app actions, and what Google's Firebase and Play Integrity
disclosures list), and paste the new full description into the store listing. Nearby's permissions are gone from the
manifest, so nothing new is declared in App content.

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

## Updating the Firebase packages

There are two sets, updated in different ways:

| What                                                                                                   | Where                                                 | Updated by                                      |
|--------------------------------------------------------------------------------------------------------|-------------------------------------------------------|-------------------------------------------------|
| The app's libraries: the Firebase BoM, and what it sets the versions of                                | `gradle/libs.versions.toml`                           | The monthly update, which proves it with builds |
| `firebase`, `@firebase/rules-unit-testing` and `firebase-tools`, for the rules' tests and the emulator | `firebase/tests/package.json`, one exact version each | By hand, as below                               |

The monthly update doesn't change the three packages of the second set, but its run summary lists the newer versions ("Report versions to
update by hand"). It does move the packages that those three depend on, in `package-lock.json`, and the gate then runs the rules' tests.
Update them when a rules test needs a newer emulator, for a security fix, or every few months.

1. **Check what the new versions need**, as a new major often needs a newer Java or Node:

    ```bash
    npm view firebase-tools@latest version engines
    npm view @firebase/rules-unit-testing@latest version engines peerDependencies
    ```

    - `firebase` and `@firebase/rules-unit-testing` go together: `peerDependencies` names the major of `firebase` that the tests' library
        works with. If it has no release for the newest `firebase` yet, stay on the older major of both.
    - `firebase-tools` names the Java it needs only when it starts the emulator. **Version 16 needs Java 25** (15 needs 21).
2. **Update `package.json` and the lock file** in the Node image that the tests run in. For an older version, name it instead of `latest`:

    ```bash
    docker run --rm -u "$(id -u):$(id -g)" -e HOME=/tmp -v "${PWD}/firebase/tests:/src" -w /src node:22-trixie-slim \
        npm install --package-lock-only --ignore-scripts --save-dev --save-exact \
        firebase@latest @firebase/rules-unit-testing@latest firebase-tools@latest
    ```

3. **Give them the Java and Node they need**:
    - Java: `openjdk-21-jre-headless` in `.github/scripts/test_database_rules.sh`. For `firebase-tools` 16, make it
        `openjdk-25-jre-headless`. `test_relay.sh` uses the Java of the machine it runs on, so check that too.
    - Node: `NODE_IMAGE` in the same script. The monthly update keeps it within its major, so a new major is done here.
4. **Test both users of these packages**, and read the output: a warning about an old Java or Node is next month's failure.

    ```bash
    .github/scripts/lint_and_tests.sh -v firebase   # The rules
    .github/scripts/test_relay.sh                   # The app's transport, on the same emulator: needs the Android build
    ```

5. **Commit** `firebase/tests/package.json`, `package-lock.json` and any changed script together, as `[Dependencies]`.

Tried on 2026-12-31 on a copy, with only the rules' tests: `firebase` 13.5.1 and `firebase-tools` 16.0.1 fail with Java 21, and pass all of
them with Java 25, on Node 22 and on Node 26. `@firebase/rules-unit-testing` 6 asks for Node 24.12 or newer, but works on 22.

To let the monthly update do this within each package's major, set `NPM_PINS=true` in `code-quality-config-overrides/update.conf`. Its gate
then runs the rules' tests, but not `test_relay.sh`. New majors stay by hand, with these steps.
