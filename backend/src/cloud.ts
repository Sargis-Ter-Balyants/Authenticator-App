import {
  createCipheriv,
  createDecipheriv,
  randomBytes,
  randomUUID,
} from "node:crypto";
import { Firestore, FieldValue, Timestamp } from "@google-cloud/firestore";
import { GoogleAuth, OAuth2Client } from "google-auth-library";
import {
  check,
  ServiceError,
  type Evidence,
  type Ledger,
  type Play,
  type Status,
} from "./purchases.js";

export class CloudPlay implements Play {
  private readonly google = new GoogleAuth({
    scopes: [
      "https://www.googleapis.com/auth/androidpublisher",
      "https://www.googleapis.com/auth/playintegrity",
    ],
  });
  constructor(
    private readonly packageName: string,
    private readonly product: string,
  ) {}
  private get base() {
    return (
      "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/" +
      encodeURIComponent(this.packageName)
    );
  }
  async evidence(token: string): Promise<Evidence> {
    try {
      return (
        await this.google.request<Evidence>({
          url:
            this.base +
            "/purchases/productsv2/tokens/" +
            encodeURIComponent(token),
          timeout: 10000,
        })
      ).data;
    } catch (e) {
      const status = (e as { response?: { status?: number } })?.response
        ?.status;
      throw new ServiceError(status === 404 || status === 400 ? 422 : 503);
    }
  }
  async acknowledge(token: string) {
    await this.google.request({
      url:
        this.base +
        "/purchases/products/" +
        encodeURIComponent(this.product) +
        "/tokens/" +
        encodeURIComponent(token) +
        ":acknowledge",
      method: "POST",
      data: {},
      timeout: 10000,
    });
  }
  async integrity(integrityToken: string) {
    return (
      await this.google.request({
        url:
          "https://playintegrity.googleapis.com/v1/" +
          encodeURIComponent(this.packageName) +
          ":decodeIntegrityToken",
        method: "POST",
        data: { integrityToken },
        timeout: 10000,
      })
    ).data;
  }
}
export class GoogleIdentities {
  private readonly client = new OAuth2Client();
  async verify(
    authorization: string | undefined,
    audience: string,
    email: string,
  ) {
    const match = /^Bearer (\S{1,16384})$/.exec(authorization ?? "");
    check(match?.[1], 401);
    try {
      const payload = (
        await this.client.verifyIdToken({ idToken: match[1], audience })
      ).getPayload();
      check(payload?.email_verified && payload.email === email, 403);
    } catch (error) {
      throw error instanceof ServiceError ? error : new ServiceError(401);
    }
  }
}

export class TokenBox {
  constructor(private readonly key: Buffer) {
    check(key.length === 32, 500);
  }
  seal(id: string, token: string) {
    const iv = randomBytes(12);
    const cipher = createCipheriv("aes-256-gcm", this.key, iv);
    cipher.setAAD(Buffer.from("purchase-v1:" + id));
    const bytes = Buffer.concat([cipher.update(token, "utf8"), cipher.final()]);
    return Buffer.concat([iv, cipher.getAuthTag(), bytes]).toString("base64");
  }
  open(id: string, sealed: string) {
    const input = Buffer.from(sealed, "base64");
    const cipher = createDecipheriv(
      "aes-256-gcm",
      this.key,
      input.subarray(0, 12),
    );
    cipher.setAAD(Buffer.from("purchase-v1:" + id));
    cipher.setAuthTag(input.subarray(12, 28));
    return Buffer.concat([
      cipher.update(input.subarray(28)),
      cipher.final(),
    ]).toString("utf8");
  }
}

export class CloudLedger implements Ledger {
  private readonly db = new Firestore();
  constructor(private readonly box: TokenBox) {}
  private doc(id: string) {
    return this.db.collection("purchases").doc(id);
  }
  async lease(id: string) {
    const lease = randomUUID();
    await this.db.runTransaction(async (tx) => {
      const doc = this.doc(id);
      const old = await tx.get(doc);
      check(Number(old.get("leaseUntil") ?? 0) <= Date.now(), 503);
      tx.set(
        doc,
        {
          lease,
          leaseUntil: Date.now() + 90000,
          ...(!old.exists
            ? { expiry: Timestamp.fromMillis(Date.now() + 86400000) }
            : {}),
        },
        { merge: true },
      );
    });
    return lease;
  }
  async save(
    id: string,
    lease: string,
    token: string,
    status: Status | "retry",
  ) {
    const doc = this.doc(id);
    await this.db.runTransaction(async (tx) => {
      const old = await tx.get(doc);
      check(old.get("lease") === lease && old.get("voided") !== true, 503);
      const next =
        status === "revoked"
          ? FieldValue.delete()
          : Timestamp.fromMillis(
              Date.now() + (status === "premium" ? 86400000 : 300000),
            );
      tx.update(doc, {
        status,
        token:
          status === "revoked" ? FieldValue.delete() : this.box.seal(id, token),
        updated: FieldValue.serverTimestamp(),
        next,
        expiry: FieldValue.delete(),
      });
    });
  }
  async voided(id: string) {
    return (await this.doc(id).get()).get("voided") === true;
  }
  async release(id: string, lease: string) {
    await this.db.runTransaction(async (tx) => {
      const doc = this.doc(id);
      const old = await tx.get(doc);
      if (old.get("lease") !== lease) return;
      if (!old.get("status")) tx.delete(doc);
      else
        tx.update(doc, {
          lease: FieldValue.delete(),
          leaseUntil: FieldValue.delete(),
          expiry: FieldValue.delete(),
        });
    });
  }
  async revoke(id: string) {
    await this.doc(id).set(
      {
        voided: true,
        status: "revoked",
        token: FieldValue.delete(),
        next: FieldValue.delete(),
        expiry: FieldValue.delete(),
        updated: FieldValue.serverTimestamp(),
      },
      { merge: true },
    );
  }
  async due() {
    const docs = await this.db
      .collection("purchases")
      .where("next", "<=", Timestamp.now())
      .orderBy("next")
      .limit(50)
      .get();
    return docs.docs.map((doc) => ({
      id: doc.id,
      token: this.box.open(doc.id, doc.get("token")),
    }));
  }
  async retryLater(id: string) {
    const doc = this.doc(id);
    await this.db.runTransaction(async (tx) => {
      const data = await tx.get(doc);
      if (data.get("token") && data.get("next")?.toMillis() <= Date.now())
        tx.update(doc, { next: Timestamp.fromMillis(Date.now() + 300000) });
    });
  }
  async limit(key: string, max: number) {
    const minute = Math.floor(Date.now() / 60000);
    const doc = this.db.collection("limits").doc(key + "_" + minute);
    await this.db.runTransaction(async (tx) => {
      const data = await tx.get(doc);
      const count = Number(data.get("count") ?? 0);
      check(count < max, 429);
      tx.set(doc, {
        count: count + 1,
        expiry: Timestamp.fromMillis((minute + 2) * 60000),
      });
    });
  }
}
