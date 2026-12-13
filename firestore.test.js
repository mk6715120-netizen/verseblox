const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";
const CHARLIE_UID = "charlie_789";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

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
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated users cannot read or write players, friendships, rooms, or games", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("players").where("searchable", "==", true).get());
  await assertFails(unauth.collection("friendships").where("memberUids", "array-contains", ALICE_UID).get());
  await assertFails(unauth.collection("rooms").where("publicRoom", "==", true).get());
  await assertFails(unauth.collection("community_games").where("publicGame", "==", true).get());
});

test("Player profile create, searchable query, and cross-user write protection", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection("players").doc(ALICE_UID).set({
      userId: ALICE_UID,
      username: "AliceBlox",
      usernameLower: "aliceblox",
      searchable: true,
      online: true,
      currentGameId: "blox_fruits",
      currentGameTitle: "Blox Fruits",
      currentServer: "Server #1",
      equippedOutfit: "outfit_noob",
      equippedHat: "hat_none",
      equippedBack: "back_none",
      equippedFace: "face_smile",
      equippedTrail: "trail_none",
      ownerTag: false,
      robux: 250,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Bob can search for searchable players
  await assertSucceeds(
    bobDb.collection("players").where("searchable", "==", true).where("usernameLower", "==", "aliceblox").get()
  );

  // Unfiltered query on players is denied
  await assertFails(bobDb.collection("players").get());

  // Bob cannot overwrite Alice's profile
  await assertFails(
    bobDb.collection("players").doc(ALICE_UID).update({ username: "Hacked", updatedAt: new Date(Date.now() - 500) })
  );

  // Alice can update her own presence
  await assertSucceeds(
    aliceDb.collection("players").doc(ALICE_UID).update({
      online: false,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Friendships: request, accept, member-scoped list, and third-party isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const now = new Date(Date.now() - 2000);
  const fId = `${ALICE_UID}_${BOB_UID}`;

  await assertSucceeds(
    aliceDb.collection("friendships").doc(fId).set({
      memberUids: [ALICE_UID, BOB_UID],
      requesterId: ALICE_UID,
      recipientId: BOB_UID,
      requesterName: "AliceBlox",
      recipientName: "BobBuilder",
      status: "pending",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Alice cannot self-accept her own request
  await assertFails(
    aliceDb.collection("friendships").doc(fId).update({
      status: "accepted",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Bob accepts
  await assertSucceeds(
    bobDb.collection("friendships").doc(fId).update({
      status: "accepted",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Alice queries her friendships
  await assertSucceeds(
    aliceDb.collection("friendships").where("memberUids", "array-contains", ALICE_UID).get()
  );

  // Charlie cannot read or list Alice & Bob's friendship
  await assertFails(charlieDb.collection("friendships").doc(fId).get());
  await assertFails(charlieDb.collection("friendships").get());
});

test("Rooms, live 3D avatars, and chat messages enforce ownership and alignment", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);
  const roomId = "blox_fruits__server_1";

  await assertSucceeds(
    aliceDb.collection("rooms").doc(roomId).set({
      gameId: "blox_fruits",
      serverName: "Server #1",
      hostId: ALICE_UID,
      publicRoom: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    bobDb.collection("rooms").doc(roomId).collection("avatars").doc(BOB_UID).set({
      userId: BOB_UID,
      roomId,
      username: "BobBuilder",
      x: 1.5,
      y: 2.0,
      z: -3.2,
      ry: 0.5,
      score: 20,
      equippedOutfit: "outfit_cyber",
      equippedHat: "hat_crown",
      equippedBack: "back_none",
      equippedFace: "face_smile",
      equippedTrail: "trail_neon",
      ownerTag: false,
      active: true,
      updatedAt: now,
    })
  );

  // Bob cannot spoof Alice's avatar document
  await assertFails(
    bobDb.collection("rooms").doc(roomId).collection("avatars").doc(ALICE_UID).set({
      userId: BOB_UID,
      roomId,
      username: "Spoof",
      x: 0, y: 0, z: 0, ry: 0, score: 0, active: true, updatedAt: now,
    })
  );

  // Alice lists active avatars in room
  await assertSucceeds(
    aliceDb.collection("rooms").doc(roomId).collection("avatars").where("active", "==", true).get()
  );

  // Chat message create & query
  await assertSucceeds(
    bobDb.collection("rooms").doc(roomId).collection("messages").doc("msg_1").set({
      userId: BOB_UID,
      roomId,
      senderName: "BobBuilder",
      text: "Hey Alice! Let's play!",
      ownerTag: false,
      visible: true,
      createdAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("rooms").doc(roomId).collection("messages").where("visible", "==", true).get()
  );
});
