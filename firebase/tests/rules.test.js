// The Realtime Database's security rules (firebase/database.rules.json) on the Firebase emulator, as each kind of phone
// meets them: the host of a room, a guest in it, a stranger, and a phone that isn't signed in. See .claude/NETPLAY.md,
// "The relay's shape". Run by .github/scripts/test_database_rules.sh.
import { readFileSync } from "node:fs";
import { after, before, beforeEach, describe, test } from "node:test";
import { assertFails, assertSucceeds, initializeTestEnvironment } from "@firebase/rules-unit-testing";

const CODE = "ABC234";
const SERVER_TIME = { ".sv": "timestamp" };
const DAY_MILLIS = 24 * 60 * 60 * 1000;

let env;

before(async () => {
    env = await initializeTestEnvironment({
        projectId: "demo-ludoplus",
        database: { rules: readFileSync(new URL("../database.rules.json", import.meta.url), "utf8"), host: "127.0.0.1", port: 9000 },
    });
});

after(async () => {
    await env.cleanup();
});

beforeEach(async () => {
    await env.clearDatabase();
});

const as = (uid) => env.authenticatedContext(uid).database();
const host = () => as("sam");
const guest = () => as("jo");
const stranger = () => as("ada");

const meta = (uid = "sam", fields = {}) => ({ host: uid, name: "Sam", protocol: 3, created: SERVER_TIME, ...fields });

/** Sam's room under CODE, with Jo in it, written past the rules; [created] is when the room was made. */
async function seedRoom(created = Date.now()) {
    await env.withSecurityRulesDisabled(async (context) => {
        await context.database().ref(`rooms/${CODE}`).set({
            meta: { host: "sam", name: "Sam", protocol: 3, created },
            hostOnline: true,
            guests: { jo: { online: true } },
            to: { jo: { m1: "{\"type\":\"welcome\"}" } },
            from: { jo: { m1: "{\"type\":\"hello\"}" } },
        });
    });
}

describe("claiming a room", () => {
    test("a signed-in phone claims a free code as its own room's host", async () => {
        await assertSucceeds(host().ref(`rooms/${CODE}/meta`).set(meta()));
    });

    test("a code already claimed can't be claimed again - by anyone", async () => {
        await assertSucceeds(host().ref(`rooms/${CODE}/meta`).set(meta()));
        await assertFails(stranger().ref(`rooms/${CODE}/meta`).set(meta("ada")));
        await assertFails(host().ref(`rooms/${CODE}/meta`).set(meta()));
    });

    test("in a transaction, a clash is refused and the host draws another code", async () => {
        await seedRoom();
        // The transaction sees the room there, and leaves it alone.
        const result = await stranger().ref(`rooms/${CODE}/meta`).transaction((now) => (now === null ? meta("ada") : undefined));
        if (result.committed) throw new Error("claimed a room already there");
        await assertSucceeds(stranger().ref("rooms/XYZ789/meta").transaction((now) => (now === null ? meta("ada") : undefined)));
    });

    test("only in its own name - under a code from the alphabet - with the server's time - and nothing else", async () => {
        await assertFails(host().ref(`rooms/${CODE}/meta`).set(meta("ada")));
        await assertFails(host().ref("rooms/ABC23O/meta").set(meta()));
        await assertFails(host().ref("rooms/abc234/meta").set(meta()));
        await assertFails(host().ref("rooms/ABC2345/meta").set(meta()));
        await assertFails(host().ref(`rooms/${CODE}/meta`).set(meta("sam", { created: Date.now() })));
        await assertFails(host().ref(`rooms/${CODE}/meta`).set(meta("sam", { extra: 1 })));
        await assertFails(host().ref(`rooms/${CODE}/meta`).set(meta("sam", { name: "" })));
        await assertFails(host().ref(`rooms/${CODE}/meta`).set(meta("sam", { name: "S".repeat(41) })));
        const { protocol: _, ...noProtocol } = meta();
        await assertFails(host().ref(`rooms/${CODE}/meta`).set(noProtocol));
    });

    test("nothing but a room's own parts goes under it", async () => {
        await seedRoom();
        await assertFails(host().ref(`rooms/${CODE}/notes`).set("hi"));
    });
});

describe("reading", () => {
    test("no phone signed out reads or writes anything", async () => {
        await seedRoom();
        const nobody = env.unauthenticatedContext().database();
        await assertFails(nobody.ref(`rooms/${CODE}/meta`).get());
        await assertFails(nobody.ref(`rooms/${CODE}/meta`).set(meta()));
        await assertFails(nobody.ref("rooms/XYZ789/meta").set(meta()));
    });

    test("rooms can't be listed - but a room's meta and whether its host is online are read by its code", async () => {
        await seedRoom();
        await assertFails(stranger().ref("rooms").get());
        await assertFails(stranger().ref(`rooms/${CODE}`).get());
        await assertSucceeds(stranger().ref(`rooms/${CODE}/meta`).get());
        await assertSucceeds(stranger().ref(`rooms/${CODE}/hostOnline`).get());
    });

    test("no phone reads another's hosts entry", async () => {
        await assertSucceeds(host().ref("hosts/sam").set(CODE));
        await assertSucceeds(host().ref("hosts/sam").get());
        await assertFails(stranger().ref("hosts/sam").get());
        await assertFails(stranger().ref("hosts").get());
    });
});

describe("presence", () => {
    test("only the host says whether it's online - as true or false", async () => {
        await seedRoom();
        await assertSucceeds(host().ref(`rooms/${CODE}/hostOnline`).set(false));
        await assertFails(host().ref(`rooms/${CODE}/hostOnline`).set("no"));
        await assertFails(guest().ref(`rooms/${CODE}/hostOnline`).set(false));
    });

    test("a guest says only whether it's online - and only for itself", async () => {
        await seedRoom();
        await assertSucceeds(guest().ref(`rooms/${CODE}/guests/jo`).set({ online: false }));
        await assertSucceeds(stranger().ref(`rooms/${CODE}/guests/ada`).set({ online: true }));
        await assertFails(stranger().ref(`rooms/${CODE}/guests/jo`).set({ online: false }));
        await assertFails(guest().ref(`rooms/${CODE}/guests/jo`).set({ online: true, name: "Jo" }));
        await assertFails(guest().ref(`rooms/${CODE}/guests/jo`).set({ online: "yes" }));
    });

    test("the host reads every guest's presence - a guest only its own", async () => {
        await seedRoom();
        await assertSucceeds(host().ref(`rooms/${CODE}/guests`).get());
        await assertSucceeds(guest().ref(`rooms/${CODE}/guests/jo`).get());
        await assertFails(guest().ref(`rooms/${CODE}/guests`).get());
        await assertFails(stranger().ref(`rooms/${CODE}/guests/jo`).get());
    });

    test("no guest joins a room with no host", async () => {
        await assertFails(guest().ref(`rooms/${CODE}/guests/jo`).set({ online: true }));
    });
});

describe("inboxes", () => {
    test("the host sends a guest messages - which only that guest reads, then removes", async () => {
        await seedRoom();
        await assertSucceeds(host().ref(`rooms/${CODE}/to/jo`).push("{\"type\":\"lobby\"}"));
        await assertSucceeds(guest().ref(`rooms/${CODE}/to/jo`).get());
        await assertFails(stranger().ref(`rooms/${CODE}/to/jo`).get());
        await assertFails(host().ref(`rooms/${CODE}/to`).get());
        await assertSucceeds(guest().ref(`rooms/${CODE}/to/jo/m1`).remove());
    });

    test("no one but the host writes to a guest's inbox - and no message is changed once sent", async () => {
        await seedRoom();
        await assertFails(guest().ref(`rooms/${CODE}/to/jo`).push("{\"type\":\"game\"}"));
        await assertFails(stranger().ref(`rooms/${CODE}/to/jo`).push("{\"type\":\"game\"}"));
        await assertFails(host().ref(`rooms/${CODE}/to/jo/m1`).set("{\"type\":\"ended\"}"));
    });

    test("a guest sends the host messages from itself alone - which only the host reads, then removes", async () => {
        await seedRoom();
        await assertSucceeds(guest().ref(`rooms/${CODE}/from/jo`).push("{\"type\":\"roll\"}"));
        await assertFails(stranger().ref(`rooms/${CODE}/from/jo`).push("{\"type\":\"leave\"}"));
        await assertSucceeds(host().ref(`rooms/${CODE}/from/jo`).get());
        await assertFails(guest().ref(`rooms/${CODE}/from/jo`).get());
        await assertFails(guest().ref(`rooms/${CODE}/from/jo/m1`).remove());
        await assertSucceeds(host().ref(`rooms/${CODE}/from/jo/m1`).remove());
    });

    test("a message is a string - under the size cap", async () => {
        await seedRoom();
        await assertFails(guest().ref(`rooms/${CODE}/from/jo`).push({ type: "roll" }));
        await assertSucceeds(host().ref(`rooms/${CODE}/to/jo`).push("x".repeat(32768)));
        await assertFails(host().ref(`rooms/${CODE}/to/jo`).push("x".repeat(32769)));
    });
});

describe("a room's end", () => {
    test("only its host removes a room", async () => {
        await seedRoom();
        await assertFails(guest().ref(`rooms/${CODE}`).remove());
        await assertFails(guest().ref(`rooms/${CODE}/meta`).remove());
        await assertSucceeds(host().ref(`rooms/${CODE}`).remove());
    });

    test("a room older than a day takes no more writes - but its host can still remove it", async () => {
        await seedRoom(Date.now() - DAY_MILLIS - 60_000);
        await assertFails(guest().ref(`rooms/${CODE}/guests/jo`).set({ online: true }));
        await assertFails(guest().ref(`rooms/${CODE}/from/jo`).push("{\"type\":\"roll\"}"));
        await assertFails(host().ref(`rooms/${CODE}/to/jo`).push("{\"type\":\"game\"}"));
        await assertFails(host().ref(`rooms/${CODE}/hostOnline`).set(true));
        await assertSucceeds(host().ref(`rooms/${CODE}`).remove());
    });

    test("a host notes its room - and no other phone's", async () => {
        await assertSucceeds(host().ref("hosts/sam").set(CODE));
        await assertFails(host().ref("hosts/sam").set("not a code"));
        await assertFails(stranger().ref("hosts/sam").set(CODE));
        await assertSucceeds(host().ref("hosts/sam").remove());
    });
});
