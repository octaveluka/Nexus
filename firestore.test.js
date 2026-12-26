const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_01";
const BOB_UID = "bob_uid_02";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(msAgo = 5000) {
  return new Date(Date.now() - msAgo);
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
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

function validProfile(uid) {
  const ts = pastDate();
  return {
    userId: uid,
    callsign: "VANGUARD",
    selectedOperatorId: "",
    selectedWeaponId: "",
    graphicsProfile: "HIGH",
    sensitivity: 1.4,
    audioVolume: 0.8,
    hudLayout: { globalScale: 1.0, globalOpacity: 0.86, fireX: 0.86, fireY: 0.68 },
    level: 1,
    xp: 0,
    matchesPlayed: 0,
    wins: 0,
    eliminations: 0,
    createdAt: ts,
    updatedAt: ts,
  };
}

test("Unauthenticated users are denied across all collections", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("users").doc(ALICE_UID).get());
  await assertFails(unauth.collection("users").doc(ALICE_UID).set(validProfile(ALICE_UID)));
  await assertFails(unauth.collection("leaderboard").get());
  await assertFails(unauth.collection("lobbies").get());
  await assertFails(unauth.collection("reports").get());
});

test("User profile: owner create, partial update, cross-user denial & immutable guards", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertSucceeds(alice.collection("users").doc(ALICE_UID).set(validProfile(ALICE_UID)));
  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).update({
      graphicsProfile: "ULTRA",
      sensitivity: 2.2,
      updatedAt: pastDate(1000),
    })
  );

  // Cross-user read/write blocked
  await assertFails(bob.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bob.collection("users").doc(ALICE_UID).update({
      callsign: "HIJACK",
      updatedAt: pastDate(1000),
    })
  );

  // Future timestamp rejected
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      callsign: "FUTURE",
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Shadow field injection rejected
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: pastDate(1000),
    })
  );
});

test("Inventory subcollection: owner CRUD and cross-user isolation", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = pastDate();

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("inventory").doc("inv_1").set({
      assetDriveId: "drive_wpn_01",
      name: "NF-Rifle",
      category: "WEAPON",
      quantity: 1,
      equipped: false,
      rarity: "RARE",
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(alice.collection("users").doc(ALICE_UID).collection("inventory").get());
  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("inventory").doc("inv_1").update({
      equipped: true,
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(bob.collection("users").doc(ALICE_UID).collection("inventory").get());
  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("inventory").doc("inv_bad").set({
      id: "inv_bad",
      assetDriveId: "drive_wpn_01",
      name: "Bad",
      category: "WEAPON",
      quantity: 1,
      equipped: false,
      rarity: "RARE",
      createdAt: ts,
      updatedAt: ts,
    })
  );
});

test("Lobbies: filtered member query succeeds, unfiltered fails, terminal state locks updates", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = pastDate();

  await assertSucceeds(
    alice.collection("lobbies").doc("lob_1").set({
      hostUserId: ALICE_UID,
      code: "NXF92K",
      mode: "SQUAD",
      status: "WAITING",
      mapDriveFileId: "map_drive_01",
      memberUids: [ALICE_UID],
      maxPlayers: 100,
      zoneStage: 0,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Exact Kotlin query: whereArrayContains("memberUids", uid)
  await assertSucceeds(
    alice.collection("lobbies").where("memberUids", "array-contains", ALICE_UID).get()
  );
  await assertFails(alice.collection("lobbies").get());

  // Bob can join while WAITING
  await assertSucceeds(
    bob.collection("lobbies").doc("lob_1").update({
      memberUids: [ALICE_UID, BOB_UID],
      updatedAt: pastDate(1000),
    })
  );

  // Host marks FINISHED -> terminal state locks subsequent updates
  await assertSucceeds(
    alice.collection("lobbies").doc("lob_1").update({
      status: "FINISHED",
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    alice.collection("lobbies").doc("lob_1").update({
      status: "WAITING",
      updatedAt: pastDate(200),
    })
  );
});

test("Leaderboard and anti-cheat reports enforce owner & query bounds", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = pastDate();

  await assertSucceeds(
    alice.collection("leaderboard").doc(ALICE_UID).set({
      userId: ALICE_UID,
      callsign: "VANGUARD",
      wins: 2,
      eliminations: 14,
      matchesPlayed: 8,
      score: 2130,
      updatedAt: ts,
    })
  );
  await assertSucceeds(alice.collection("leaderboard").where("score", ">=", 0).get());
  await assertFails(
    bob.collection("leaderboard").doc(ALICE_UID).update({
      score: 9999,
      updatedAt: pastDate(1000),
    })
  );

  await assertSucceeds(
    alice.collection("reports").doc("rep_1").set({
      reporterId: ALICE_UID,
      category: "SPEEDHACK",
      targetId: "player_x",
      reason: "Vitesse de deplacement anormalement elevee.",
      severity: "MEDIUM",
      createdAt: ts,
    })
  );
  await assertSucceeds(alice.collection("reports").where("reporterId", "==", ALICE_UID).get());
  await assertFails(bob.collection("reports").where("reporterId", "==", ALICE_UID).get());
});
