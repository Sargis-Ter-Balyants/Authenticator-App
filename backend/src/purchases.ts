import { createHash, timingSafeEqual } from "node:crypto";

export type Status = "premium" | "revoked" | "pending";
export class ServiceError extends Error {
  constructor(readonly status: number) {
    super("Purchase service request failed");
  }
}
export function check(ok: unknown, status: number): asserts ok {
  if (!ok) throw new ServiceError(status);
}
export function object(value: unknown): Record<string, unknown> {
  check(
    value !== null && typeof value === "object" && !Array.isArray(value),
    400,
  );
  return value as Record<string, unknown>;
}
export const digest = (value: string) =>
  createHash("sha256").update(value).digest("base64url");
export function tokenOf(value: unknown): string {
  check(
    typeof value === "string" &&
      value.length >= 8 &&
      value.length <= 4096 &&
      /^[!-~]+$/.test(value),
    400,
  );
  return value;
}
export function bind(packageName: string, product: string, token: string) {
  return digest([packageName, product, token].join("\n"));
}
export interface Evidence {
  productLineItem?: {
    productId?: string;
    productOfferDetails?: {
      consumptionState?: string;
      refundableQuantity?: number;
      rentOfferDetails?: object;
    };
  }[];
  purchaseStateContext?: { purchaseState?: string };
  acknowledgementState?: string;
}
export interface Play {
  evidence(token: string): Promise<Evidence>;
  acknowledge(token: string): Promise<void>;
}
export interface Ledger {
  lease(id: string): Promise<string>;
  save(
    id: string,
    lease: string,
    token: string,
    status: Status | "retry",
  ): Promise<void>;
  release(id: string, lease: string): Promise<void>;
  voided(id: string): Promise<boolean>;
  revoke(id: string): Promise<void>;
}
export class Purchases {
  constructor(
    private readonly product: string,
    private readonly play: Play,
    private readonly ledger: Ledger,
  ) {}
  async reconcile(input: unknown): Promise<Status> {
    const token = tokenOf(input);
    const key = digest(token);
    const lease = await this.ledger.lease(key);
    try {
      if (await this.ledger.voided(key)) return "revoked";
      const evidence = await this.play.evidence(token);
      const line = evidence.productLineItem;
      check(line?.length === 1 && line[0]?.productId === this.product, 422);
      const state = evidence.purchaseStateContext?.purchaseState;
      const offer = line[0].productOfferDetails;
      check(!offer?.rentOfferDetails, 422);
      if (
        state === "CANCELLED" ||
        offer?.consumptionState === "CONSUMPTION_STATE_CONSUMED" ||
        (state === "PURCHASED" && offer?.refundableQuantity === 0)
      ) {
        await this.ledger.save(key, lease, token, "revoked");
        return "revoked";
      }
      if (state === "PENDING") {
        await this.ledger.save(key, lease, token, "pending");
        return "pending";
      }
      check(state === "PURCHASED", 503);
      if (
        evidence.acknowledgementState !== "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED"
      ) {
        check(
          evidence.acknowledgementState === "ACKNOWLEDGEMENT_STATE_PENDING",
          503,
        );
        await this.ledger.save(key, lease, token, "retry");
        await this.play.acknowledge(token);
      }
      await this.ledger.save(key, lease, token, "premium");
      return "premium";
    } finally {
      await this.ledger.release(key, lease);
    }
  }
}
export function checkIntegrity(
  payload: unknown,
  packageName: string,
  expectedHash: string,
  now = Date.now(),
) {
  const external = object(object(payload).tokenPayloadExternal);
  const request = object(external.requestDetails);
  const app = object(external.appIntegrity);
  const device = object(external.deviceIntegrity);
  const licensing = object(external.accountDetails);
  const timestamp = Number(request.timestampMillis);
  const actual = Buffer.from(String(request.requestHash ?? ""));
  const expected = Buffer.from(expectedHash);
  check(
    Number.isSafeInteger(timestamp) &&
      timestamp <= now + 10000 &&
      timestamp >= now - 120000,
    403,
  );
  check(
    request.requestPackageName === packageName &&
      app.packageName === packageName &&
      app.appRecognitionVerdict === "PLAY_RECOGNIZED",
    403,
  );
  check(
    actual.length === expected.length && timingSafeEqual(actual, expected),
    403,
  );
  check(
    Array.isArray(device.deviceRecognitionVerdict) &&
      device.deviceRecognitionVerdict.includes("MEETS_DEVICE_INTEGRITY"),
    403,
  );
  check(licensing.appLicensingVerdict === "LICENSED", 403);
}
