const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const SHIPPER_A = "shipper_a";
const SHIPPER_B = "shipper_b";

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

test("Unauthenticated user cannot read or write shippers or orders", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("shippers").doc(SHIPPER_A).get());
  await assertFails(unauth.collection("orders").where("shipperId", "==", SHIPPER_A).get());
});

test("Shipper profile: owner can update FCM token and GPS, but cannot unlock Khóa status", async () => {
  const past = new Date(Date.now() - 5000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("shippers").doc(SHIPPER_A).set({
      uid: SHIPPER_A,
      name: "Nguyễn Văn A",
      status: "Hoạt động",
      isOnline: false,
      createdAt: past,
      updatedAt: past,
    });
    await ctx.firestore().collection("shippers").doc(SHIPPER_B).set({
      uid: SHIPPER_B,
      name: "Trần Văn B",
      status: "Khóa",
      isOnline: false,
      createdAt: past,
      updatedAt: past,
    });
  });

  const dbA = testEnv.authenticatedContext(SHIPPER_A).firestore();
  const dbB = testEnv.authenticatedContext(SHIPPER_B).firestore();

  // Owner updates FCM token & GPS
  await assertSucceeds(
    dbA.collection("shippers").doc(SHIPPER_A).update({
      fcmToken: "fcm_token_xyz",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(
    dbA.collection("shippers").doc(SHIPPER_A).update({
      isOnline: true,
      lat: 10.7769,
      lng: 106.7009,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Locked shipper B cannot update own status or GPS
  await assertFails(
    dbB.collection("shippers").doc(SHIPPER_B).update({
      status: "Hoạt động",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    dbB.collection("shippers").doc(SHIPPER_B).update({
      isOnline: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cross-shipper read denied
  await assertFails(dbA.collection("shippers").doc(SHIPPER_B).get());

  // Shipper stored under custom Document ID (different from uid) can be queried by uid and updated
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("shippers").doc("office_shipper_001").set({
      uid: SHIPPER_A,
      name: "Nguyễn Văn A",
      status: "Hoạt động",
      isOnline: false,
      createdAt: past,
      updatedAt: past,
    });
  });
  await assertSucceeds(dbA.collection("shippers").where("uid", "==", SHIPPER_A).get());
  await assertSucceeds(
    dbA.collection("shippers").doc("office_shipper_001").update({
      fcmToken: "custom_doc_token",
      updatedAt: new Date(Date.now() - 400),
    })
  );
});

test("Orders: shipper queries own orders, progresses workflow, attaches bill, terminal lock enforced", async () => {
  const past = new Date(Date.now() - 10000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("orders").doc("ord_1").set({
      orderCode: "ORD-1024",
      shipperId: SHIPPER_A,
      clinicName: "Nha Khoa Tâm Đức",
      address: "123 Nguyễn Trãi, Q.1, TP.HCM",
      phone: "0909123456",
      orderType: "Lấy mẫu",
      status: "Chờ nhận",
      shippingFee: 30000,
      codAmount: 500000,
      createdAt: past,
      updatedAt: past,
    });
  });

  const dbA = testEnv.authenticatedContext(SHIPPER_A).firestore();
  const dbB = testEnv.authenticatedContext(SHIPPER_B).firestore();

  // Filtered query succeeds, unfiltered query fails
  await assertSucceeds(dbA.collection("orders").where("shipperId", "==", SHIPPER_A).get());
  await assertFails(dbA.collection("orders").get());
  await assertFails(dbB.collection("orders").doc("ord_1").get());

  // Accept -> Picked up -> Bill URL -> Complete
  await assertSucceeds(
    dbA.collection("orders").doc("ord_1").update({
      status: "Đã nhận",
      updatedAt: new Date(Date.now() - 4000),
    })
  );
  await assertSucceeds(
    dbA.collection("orders").doc("ord_1").update({
      status: "Đã lấy mẫu / Đã lấy hàng",
      updatedAt: new Date(Date.now() - 3000),
    })
  );
  await assertSucceeds(
    dbA.collection("orders").doc("ord_1").update({
      billImageUrl: "https://firebasestorage.googleapis.com/v0/b/summer-abode-klhpf.firebasestorage.app/o/bills%2Ford_1.jpg",
      updatedAt: new Date(Date.now() - 2000),
    })
  );
  await assertSucceeds(
    dbA.collection("orders").doc("ord_1").update({
      status: "Hoàn thành",
      completedAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Terminal lock: cannot modify after Hoàn thành
  await assertFails(
    dbA.collection("orders").doc("ord_1").update({
      status: "Đã nhận",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});
