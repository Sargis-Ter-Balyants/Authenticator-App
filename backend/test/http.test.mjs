import test from "node:test";
import assert from "node:assert/strict";
import { spawn } from "node:child_process";
import { randomBytes } from "node:crypto";
import { createServer } from "node:net";
import { once } from "node:events";
import { setTimeout } from "node:timers/promises";

test("service HTTP health, webhook authorization, body size and content type", async (t) => {
  const probe = createServer().listen(0, "127.0.0.1");
  await once(probe, "listening");
  const { port } = probe.address();
  await new Promise((resolve) => probe.close(resolve));
  const env = {
    ...process.env,
    PORT: String(port),
    HOST: "127.0.0.1",
    ANDROID_PACKAGE: "dev.authvault.fixture",
    PUBSUB_SUBSCRIPTION: "projects/fixture/subscriptions/fixture",
    OIDC_AUDIENCE: "https://fixture.invalid",
    PUSH_SERVICE_ACCOUNT: "push@example.invalid",
    SCHEDULER_SERVICE_ACCOUNT: "scheduler@example.invalid",
    TOKEN_KEY_BASE64: randomBytes(32).toString("base64"),
  };
  const child = spawn(process.execPath, ["dist/server.js"], {
    env,
    stdio: "ignore",
  });
  t.after(async () => {
    if (child.exitCode === null) {
      const closed = once(child, "exit");
      child.kill();
      await closed;
    }
  });
  const url = "http://127.0.0.1:" + port;
  let health;
  for (let i = 0; i < 100; i++) {
    try {
      health = await fetch(url + "/healthz");
      break;
    } catch {
      await setTimeout(100);
    }
  }
  assert.deepEqual(await health.json(), { ok: true });
  const post = (path, body, type = "application/json") =>
    fetch(url + path, {
      method: "POST",
      headers: { "content-type": type },
      body,
    });
  assert.equal((await post("/v1/rtdn", "{}")).status, 401);
  assert.equal((await post("/v1/verify", "x".repeat(35000))).status, 413);
  assert.equal((await post("/v1/verify", "hello", "text/plain")).status, 415);
  assert.equal((await post("/v1/verify", "{")).status, 400);
});
