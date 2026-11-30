import {
  bind,
  check,
  checkIntegrity,
  digest,
  object,
  Purchases,
  ServiceError,
  tokenOf,
} from "./purchases.js";

export interface HandlerDeps {
  packageName: string;
  product: string;
  subscription: string;
  purchases: Purchases;
  verifyIdentity(
    header: string | undefined,
    caller: "push" | "scheduler",
  ): Promise<void>;
  decodeIntegrity(token: string): Promise<unknown>;
  limit(key: string, limit: number): Promise<void>;
  revoke(id: string): Promise<void>;
  runQueue(): Promise<void>;
}
export async function dispatch(
  d: HandlerDeps,
  method: string,
  path: string,
  auth: string | undefined,
  input: unknown,
) {
  if (method === "GET" && path === "/healthz") return { ok: true };
  check(method === "POST", 405);
  const body = object(input);
  if (path === "/v1/verify") {
    check(
      Object.keys(body).every((k) =>
        [
          "packageName",
          "productId",
          "purchaseToken",
          "integrityToken",
        ].includes(k),
      ),
      400,
    );
    check(
      body.packageName === d.packageName && body.productId === d.product,
      400,
    );
    const token = tokenOf(body.purchaseToken);
    check(
      typeof body.integrityToken === "string" &&
        body.integrityToken.length >= 8 &&
        body.integrityToken.length <= 24000,
      400,
    );
    await d.limit("global", 240);
    await d.limit(digest(token), 15);
    checkIntegrity(
      await d.decodeIntegrity(body.integrityToken),
      d.packageName,
      bind(d.packageName, d.product, token),
    );
    return { status: await d.purchases.reconcile(token) };
  }
  if (path === "/v1/rtdn") {
    await d.verifyIdentity(auth, "push");
    check(body.subscription === d.subscription, 403);
    const message = object(body.message);
    check(
      typeof message.data === "string" && message.data.length <= 20000,
      400,
    );
    let notification: Record<string, unknown>;
    try {
      notification = object(
        JSON.parse(Buffer.from(message.data, "base64").toString("utf8")),
      );
    } catch {
      throw new ServiceError(400);
    }
    if (notification.packageName !== d.packageName) return { ok: true };
    if (notification.oneTimeProductNotification) {
      const n = object(notification.oneTimeProductNotification);
      if (n.sku === d.product) await d.purchases.reconcile(n.purchaseToken);
    } else if (notification.voidedPurchaseNotification) {
      const n = object(notification.voidedPurchaseNotification);
      if (n.productType === 2 && n.refundType === 1)
        await d.revoke(digest(tokenOf(n.purchaseToken)));
    }
    return { ok: true };
  }
  if (path === "/v1/reconcile") {
    await d.verifyIdentity(auth, "scheduler");
    await d.runQueue();
    return { ok: true };
  }
  throw new ServiceError(404);
}
