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
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user: cannot read or write user profile or subcollections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("attempts").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("attempts").doc("q1").set({
      userId: ALICE_UID,
      vignetteId: "q1",
      subjectTrackId: "surgery",
      selectedOption: "A",
      correct: true,
      attemptedAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Authenticated owner: valid profile, attempt, note, anki card, and tutor message succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const past = new Date(Date.now() - 5000);

  // UserProfile create & partial update
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Dr. Alice",
      email: "alice@example.com",
      selectedExamTrack: "USMLE_STEP_3",
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      selectedExamTrack: "ERMP_2027",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Ghost field rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // VignetteAttempt create, list & update
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("attempts").doc("ermp_2019_p1_1").set({
      userId: ALICE_UID,
      vignetteId: "ermp_2019_p1_1",
      subjectTrackId: "internal_medicine",
      selectedOption: "C",
      correct: true,
      attemptedAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("attempts").get());

  // NotebookNote create & bookmark toggle
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("notes").doc("note_01_cardio_neuro").set({
      userId: ALICE_UID,
      notebookId: "01_IM_Cardio_Pulm_CritCare_Neuro",
      subjectTrackId: "internal_medicine",
      title: "STEMI Management",
      cleanedMarkdown: "## Guideline Pearl",
      bookmarked: true,
      userIngested: false,
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("notes").doc("note_01_cardio_neuro").update({
      bookmarked: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // AnkiCard create & mastery toggle
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("anki_cards").doc("anki_1").set({
      userId: ALICE_UID,
      track: "CLOZE_TSV",
      subjectTrackId: "surgery",
      front: "{{c1::Needle decompression}} for tension pneumothorax",
      back: "2nd ICS / 4th-5th ICS anterior axillary line",
      extra: "ATLS 11th Edition",
      confidenceTag: "VERIFIED",
      mastered: false,
      aiGenerated: false,
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("anki_cards").doc("anki_1").update({
      mastered: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // TutorMessage create (immutable)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("tutor_messages").doc("msg_1").set({
      userId: ALICE_UID,
      role: "user",
      content: "What is the next best step for tension pneumothorax?",
      modeLabel: "Socratic Mentor",
      groundingSources: "",
      createdAt: past,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("tutor_messages").doc("msg_1").update({
      content: "Tampered",
    })
  );
});

test("Cross-user isolation & future timestamp rejection", async () => {
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();

  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("attempts").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("attempts").doc("q1").set({
      userId: ALICE_UID,
      vignetteId: "q1",
      subjectTrackId: "surgery",
      selectedOption: "A",
      correct: false,
      attemptedAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Future timestamp rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("attempts").doc("q_future").set({
      userId: ALICE_UID,
      vignetteId: "q_future",
      subjectTrackId: "surgery",
      selectedOption: "A",
      correct: true,
      attemptedAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});
