import { createServer, type IncomingMessage } from "node:http";
import { CloudLedger, CloudPlay, GoogleIdentities, TokenBox } from "./cloud.js";
import { dispatch, type HandlerDeps } from "./handler.js";
import { check, Purchases, ServiceError } from "./purchases.js";

function env(name: string): string {
  const value = process.env[name];
  if (!value) throw new Error("Missing configuration " + name);
  return value;
}
const packageName = env("ANDROID_PACKAGE");
const product = "premium_lifetime";
const subscription = env("PUBSUB_SUBSCRIPTION");
const audience = env("OIDC_AUDIENCE");
const push = env("PUSH_SERVICE_ACCOUNT");
const scheduler = env("SCHEDULER_SERVICE_ACCOUNT");
const play = new CloudPlay(packageName, product);
const ledger = new CloudLedger(
  new TokenBox(Buffer.from(env("TOKEN_KEY_BASE64"), "base64")),
);
const purchases = new Purchases(product, play, ledger);
const identities = new GoogleIdentities();
const deps: HandlerDeps = {
  packageName,
  product,
  subscription,
  purchases,
  decodeIntegrity: (token) => play.integrity(token),
  verifyIdentity: (header, caller) =>
    identities.verify(header, audience, caller === "push" ? push : scheduler),
  limit: (key, max) => ledger.limit(key, max),
  revoke: (id) => ledger.revoke(id),
  runQueue: async () => {
    const due = await ledger.due();
    for (let offset = 0; offset < due.length; offset += 5) {
      await Promise.all(
        due.slice(offset, offset + 5).map(async (item) => {
          try {
            await purchases.reconcile(item.token);
          } catch {
            await ledger.retryLater(item.id);
          }
        }),
      );
    }
  },
};
async function read(req: IncomingMessage) {
  check(
    (req.headers["content-type"] ?? "").split(";")[0] === "application/json",
    415,
  );
  check(Number(req.headers["content-length"] ?? 0) <= 32768, 413);
  const chunks: Buffer[] = [];
  let length = 0;
  for await (const chunk of req) {
    const bytes = Buffer.from(chunk);
    length += bytes.length;
    check(length <= 32768, 413);
    chunks.push(bytes);
  }
  try {
    return JSON.parse(Buffer.concat(chunks).toString("utf8")) as unknown;
  } catch {
    throw new ServiceError(400);
  }
}
const server = createServer(
  { maxHeaderSize: 20000, requestTimeout: 30000 },
  async (req, res) => {
    res.setHeader("cache-control", "no-store");
    res.setHeader("content-type", "application/json; charset=utf-8");
    try {
      const result = await dispatch(
        deps,
        req.method ?? "",
        req.url ?? "",
        req.headers.authorization,
        req.method === "POST" ? await read(req) : {},
      );
      res.end(JSON.stringify(result));
    } catch (error) {
      res.statusCode = error instanceof ServiceError ? error.status : 503;
      res.end(JSON.stringify({ error: "request_failed" }));
    }
  },
);
server.listen(Number(process.env.PORT ?? 8080), process.env.HOST ?? "0.0.0.0");
process.once("SIGTERM", () => server.close());
