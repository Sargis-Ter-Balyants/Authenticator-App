import test from "node:test";
import assert from "node:assert/strict";
import { randomBytes } from "node:crypto";
import {
  Purchases,
  ServiceError,
  bind,
  checkIntegrity,
  digest,
  tokenOf,
} from "../dist/purchases.js";
import { dispatch } from "../dist/handler.js";
import { GoogleIdentities, TokenBox } from "../dist/cloud.js";

const name = "dev.authvault.fixture";
const product = "premium_lifetime";
const receipt = "synthetic-test-receipt";
function fixture() {
  const evidence = {
    productLineItem: [
      {
        productId: product,
        productOfferDetails: {
          consumptionState: "CONSUMPTION_STATE_YET_TO_BE_CONSUMED",
          refundableQuantity: 1,
        },
      },
    ],
    purchaseStateContext: { purchaseState: "PURCHASED" },
    acknowledgementState: "ACKNOWLEDGEMENT_STATE_PENDING",
  };
  const f = {
    evidence,
    acks: 0,
    rows: [],
    voided: false,
    ackFails: false,
    offline: false,
    locked: false,
  };
  f.play = {
    evidence: async () => {
      if (f.offline) throw new ServiceError(503);
      return evidence;
    },
    acknowledge: async () => {
      if (f.ackFails) throw new ServiceError(503);
      f.acks++;
      evidence.acknowledgementState = "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED";
    },
  };
  f.ledger = {
    lease: async () => {
      if (f.locked) throw new ServiceError(503);
      f.locked = true;
      return "owner";
    },
    save: async (id, lease, token, status) => {
      assert.equal(id, digest(receipt));
      assert.equal(lease, "owner");
      assert.equal(token, receipt);
      f.rows.push(status);
    },
    voided: async () => f.voided,
    revoke: async () => {
      f.voided = true;
    },
    release: async () => {
      f.locked = false;
    },
  };
  f.purchases = new Purchases(product, f.play, f.ledger);
  return f;
}
function integrity(hash, now = Date.now()) {
  return {
    tokenPayloadExternal: {
      requestDetails: {
        requestPackageName: name,
        requestHash: hash,
        timestampMillis: String(now),
      },
      appIntegrity: {
        packageName: name,
        appRecognitionVerdict: "PLAY_RECOGNIZED",
      },
      deviceIntegrity: { deviceRecognitionVerdict: ["MEETS_DEVICE_INTEGRITY"] },
      accountDetails: { appLicensingVerdict: "LICENSED" },
    },
  };
}
function service(f) {
  return {
    packageName: name,
    product,
    subscription: "projects/fixture/subscriptions/fixture",
    purchases: f.purchases,
    verifyIdentity: async (header, caller) => {
      if (header !== "fixture-" + caller) throw new ServiceError(401);
    },
    decodeIntegrity: async () => integrity(bind(name, product, receipt)),
    limit: async () => {},
    revoke: async (id) => {
      assert.equal(id, digest(receipt));
      f.voided = true;
    },
    runQueue: async () => {},
  };
}
const body = {
  packageName: name,
  productId: product,
  purchaseToken: receipt,
  integrityToken: "synthetic-integrity",
};
const rejectsCode = (fn, code) =>
  assert.rejects(fn, (e) => e instanceof ServiceError && e.status === code);
test("verified purchase and duplicate requests acknowledge exactly once", async () => {
  const f = fixture(),
    d = service(f);
  for (let i = 0; i < 2; i++)
    assert.deepEqual(await dispatch(d, "POST", "/v1/verify", undefined, body), {
      status: "premium",
    });
  assert.equal(f.acks, 1);
  assert.deepEqual(f.rows, ["retry", "premium", "premium"]);
});
test("transient acknowledgment failure leaves a retryable ledger entry", async () => {
  const f = fixture();
  f.ackFails = true;
  await rejectsCode(() => f.purchases.reconcile(receipt), 503);
  assert.deepEqual(f.rows, ["retry"]);
  assert.equal(f.locked, false);
  f.ackFails = false;
  assert.equal(await f.purchases.reconcile(receipt), "premium");
  assert.equal(f.acks, 1);
});
test("pending, cancellation, refunds and consumption reconcile without new grants", async () => {
  for (const mode of ["PENDING", "CANCELLED", "refunded", "consumed"]) {
    const f = fixture();
    if (mode === "refunded")
      f.evidence.productLineItem[0].productOfferDetails.refundableQuantity = 0;
    else if (mode === "consumed")
      f.evidence.productLineItem[0].productOfferDetails.consumptionState =
        "CONSUMPTION_STATE_CONSUMED";
    else f.evidence.purchaseStateContext.purchaseState = mode;
    assert.equal(
      await f.purchases.reconcile(receipt),
      mode === "PENDING" ? "pending" : "revoked",
    );
    assert.equal(f.acks, 0);
  }
});
test("invalid or unavailable publisher evidence cannot grant a purchase", async () => {
  const f = fixture();
  f.offline = true;
  await rejectsCode(() => f.purchases.reconcile(receipt), 503);
  f.offline = false;
  f.evidence.productLineItem[0].productId = "different";
  await rejectsCode(() => f.purchases.reconcile(receipt), 422);
  f.evidence.productLineItem[0].productId = product;
  f.evidence.productLineItem[0].productOfferDetails.rentOfferDetails = {};
  await rejectsCode(() => f.purchases.reconcile(receipt), 422);
  assert.equal(f.rows.length, 0);
});
test("unrecognized purchase and acknowledgement states fail closed", async () => {
  const f = fixture();
  f.evidence.purchaseStateContext.purchaseState = "FUTURE";
  await rejectsCode(() => f.purchases.reconcile(receipt), 503);
  f.evidence.purchaseStateContext.purchaseState = "PURCHASED";
  f.evidence.acknowledgementState = "UNSPECIFIED";
  await rejectsCode(() => f.purchases.reconcile(receipt), 503);
  assert.equal(f.rows.length, 0);
});
test("verify handler enforces expected fields and input bounds", async () => {
  const d = service(fixture());
  for (const malformed of [
    { ...body, extra: "field" },
    { ...body, productId: "wrong" },
    { ...body, packageName: "wrong" },
    { ...body, purchaseToken: "\n" },
    { ...body, integrityToken: "x".repeat(24001) },
    { ...body, purchaseToken: "a".repeat(4097) },
    [],
  ]) {
    await rejectsCode(
      () => dispatch(d, "POST", "/v1/verify", undefined, malformed),
      400,
    );
  }
  assert.throws(() => tokenOf(23));
  assert.throws(() => tokenOf("embedded space"));
});
test("integrity verifies request binding and integrity, license, freshness and application", () => {
  const hash = bind(name, product, receipt);
  const now = 1_800_000_000_000;
  checkIntegrity(integrity(hash, now), name, hash, now);
  for (const change of [
    (p) =>
      (p.requestDetails.requestHash = bind(name, product, "another-token")),
    (p) => (p.requestDetails.timestampMillis = String(now - 121000)),
    (p) => (p.requestDetails.timestampMillis = String(now + 11000)),
    (p) => (p.deviceIntegrity.deviceRecognitionVerdict = []),
    (p) => (p.accountDetails.appLicensingVerdict = "UNLICENSED"),
    (p) => (p.appIntegrity.packageName = "other"),
    (p) => (p.appIntegrity.appRecognitionVerdict = "UNRECOGNIZED_VERSION"),
  ]) {
    const payload = integrity(hash, now);
    change(payload.tokenPayloadExternal);
    assert.throws(() => checkIntegrity(payload, name, hash, now));
  }
});
test("per-token rate limit protects attestation and purchase API calls", async () => {
  const f = fixture(),
    d = service(f);
  const keys = [];
  d.limit = async (k, max) => {
    keys.push([k, max]);
    if (k !== "global") throw new ServiceError(429);
  };
  d.decodeIntegrity = async () => {
    throw new Error("must not run");
  };
  await rejectsCode(
    () => dispatch(d, "POST", "/v1/verify", undefined, body),
    429,
  );
  assert.deepEqual(keys, [
    ["global", 240],
    [digest(receipt), 15],
  ]);
});
test("authenticated RTDN rejects wrong audience principal or subscription and accepts duplicate voids", async () => {
  const f = fixture(),
    d = service(f);
  const envelope = {
    subscription: d.subscription,
    message: {
      data: Buffer.from(
        JSON.stringify({
          packageName: name,
          voidedPurchaseNotification: {
            productType: 2,
            refundType: 1,
            purchaseToken: receipt,
          },
        }),
      ).toString("base64"),
    },
  };
  await rejectsCode(
    () => dispatch(d, "POST", "/v1/rtdn", undefined, envelope),
    401,
  );
  await rejectsCode(
    () =>
      dispatch(d, "POST", "/v1/rtdn", "fixture-push", {
        ...envelope,
        subscription: "untrusted",
      }),
    403,
  );
  for (let i = 0; i < 2; i++)
    assert.deepEqual(
      await dispatch(d, "POST", "/v1/rtdn", "fixture-push", envelope),
      { ok: true },
    );
  f.offline = true;
  assert.equal(await f.purchases.reconcile(receipt), "revoked");
  assert.equal(f.acks, 0);
});
test("purchase RTDN uses authoritative state and scheduler enforces an independent principal", async () => {
  const f = fixture(),
    d = service(f);
  const data = Buffer.from(
    JSON.stringify({
      packageName: name,
      oneTimeProductNotification: { sku: product, purchaseToken: receipt },
    }),
  ).toString("base64");
  await dispatch(d, "POST", "/v1/rtdn", "fixture-push", {
    subscription: d.subscription,
    message: { data },
  });
  assert.equal(f.acks, 1);
  await rejectsCode(
    () => dispatch(d, "POST", "/v1/reconcile", "fixture-push", {}),
    401,
  );
  assert.deepEqual(
    await dispatch(d, "POST", "/v1/reconcile", "fixture-scheduler", {}),
    { ok: true },
  );
});
test("token encryption authenticates record identity, uses fresh nonces and rejects corruption", () => {
  const box = new TokenBox(randomBytes(32)),
    id = digest(receipt);
  const first = box.seal(id, receipt);
  assert.notEqual(first, box.seal(id, receipt));
  assert.equal(box.open(id, first), receipt);
  assert.throws(() => box.open("other", first));
  const corrupted = Buffer.from(first, "base64");
  corrupted[12] ^= 1;
  assert.throws(() => box.open(id, corrupted.toString("base64")));
});
test("health endpoint needs no privileged service and OIDC parser rejects missing token", async () => {
  assert.deepEqual(
    await dispatch(service(fixture()), "GET", "/healthz", undefined, {}),
    { ok: true },
  );
  await rejectsCode(
    () =>
      new GoogleIdentities().verify(
        undefined,
        "fixture-audience",
        "push@example.invalid",
      ),
    401,
  );
});
