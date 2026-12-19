const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_001";
const BOB_UID = "bob_uid_002";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validFavoritePayload(ts = new Date(Date.now() - 2000)) {
  return {
    title: "Midnight City",
    artist: "M83",
    album: "Hurry Up, We're Dreaming",
    genre: "Electronic",
    artworkUrl: "https://is1-ssl.mzstatic.com/image/thumb/600x600bb.jpg",
    previewUrl: "https://audio-ssl.itunes.apple.com/preview.m4a",
    durationMs: 30000,
    trackTimeMillis: 243000,
    createdAt: ts,
  };
}

function validPlaylistPayload(ts = new Date(Date.now() - 2000)) {
  return {
    name: "Late Night Drives",
    description: "Synthwave and ambient cuts",
    coverUrl: "",
    trackCount: 0,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validPlaylistTrackPayload(order = 0, ts = new Date(Date.now() - 2000)) {
  return {
    title: "Nightcall",
    artist: "Kavinsky",
    album: "OutRun",
    genre: "Electronic",
    artworkUrl: "https://is1-ssl.mzstatic.com/image/thumb/600x600bb.jpg",
    previewUrl: "https://audio-ssl.itunes.apple.com/nightcall.m4a",
    durationMs: 30000,
    trackTimeMillis: 258000,
    order,
    addedAt: ts,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users are denied reads and writes across all collections", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  const ts = new Date(Date.now() - 1000);

  await assertFails(db.collection("users").doc(ALICE_UID).get());
  await assertFails(
    db.collection("users").doc(ALICE_UID).set({
      displayName: "Alice",
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(db.collection("users").doc(ALICE_UID).collection("favorites").get());
  await assertFails(
    db.collection("users").doc(ALICE_UID).collection("favorites").doc("12345").set(validFavoritePayload(ts))
  );
  await assertFails(db.collection("users").doc(ALICE_UID).collection("playlists").get());
  await assertFails(
    db.collection("users").doc(ALICE_UID).collection("playlists").doc("pl_1").set(validPlaylistPayload(ts))
  );
});

test("Owner can create and update profile; rejects ghost fields and future timestamps", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      displayName: "Alice Studio",
      photoUrl: "https://example.com/avatar.jpg",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice Mastering",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject ghost field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Time Traveler",
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Reject immutable createdAt mutation
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Favorites CRUD, list alignment, and extra-ID rejection", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const favRef = aliceDb.collection("users").doc(ALICE_UID).collection("favorites");

  // Empty list query succeeds without undefined property error
  await assertSucceeds(favRef.get());

  // Valid create (no @DocumentId `id` field)
  await assertSucceeds(favRef.doc("1440857781").set(validFavoritePayload()));
  await assertSucceeds(favRef.get());

  // Reject unexpected `id` field in document body
  await assertFails(
    favRef.doc("999999").set({
      id: "999999",
      ...validFavoritePayload(),
    })
  );

  // Valid delete
  await assertSucceeds(favRef.doc("1440857781").delete());
});

test("Cross-user isolation blocks Bob from reading or modifying Alice's data", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).collection("favorites").doc("123").set(validFavoritePayload());
    await db.collection("users").doc(ALICE_UID).collection("playlists").doc("pl_alice").set(validPlaylistPayload());
    await db
      .collection("users")
      .doc(ALICE_UID)
      .collection("playlists")
      .doc("pl_alice")
      .collection("tracks")
      .doc("t_1")
      .set(validPlaylistTrackPayload());
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("favorites").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("favorites").doc("123").delete());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("playlists").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("playlists").doc("pl_alice").update({
      name: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("playlists").doc("pl_alice").collection("tracks").get()
  );
});

test("Playlist and track lifecycle enforces parent existence and partial update allowlist", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const playlists = aliceDb.collection("users").doc(ALICE_UID).collection("playlists");
  const plRef = playlists.doc("pl_synth");

  // Cannot add track to non-existent playlist
  await assertFails(plRef.collection("tracks").doc("t_orphan").set(validPlaylistTrackPayload()));

  // Create playlist
  await assertSucceeds(plRef.set(validPlaylistPayload()));

  // Add track to existing playlist + update playlist trackCount & coverUrl
  await assertSucceeds(plRef.collection("tracks").doc("t_1").set(validPlaylistTrackPayload(0)));
  await assertSucceeds(
    plRef.update({
      trackCount: 1,
      coverUrl: "https://is1-ssl.mzstatic.com/image/thumb/600x600bb.jpg",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Rename playlist
  await assertSucceeds(
    plRef.update({
      name: "Neon Nights",
      description: "Updated mix",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // List tracks matches Kotlin query
  await assertSucceeds(plRef.collection("tracks").get());

  // Reject invalid empty playlist name
  await assertFails(
    plRef.update({
      name: "",
      description: "Bad name",
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Delete track and playlist
  await assertSucceeds(plRef.collection("tracks").doc("t_1").delete());
  await assertSucceeds(plRef.delete());
});
