# Purchase verification on Cloud Run

The TypeScript service accepts purchase evidence, communicates with Play and maintains a minimal Firestore ledger. The Android app and the Google push and scheduler endpoints share the Cloud Run service. User vaults, account labels and OTPs have no fields in the verification request schema.

## Local development

Use Node.js 24 or 26. From `backend/`, run `npm ci`, `npm run check`, `npm test` and `npm run build`. Tests inject Play, ledger, identity, limiter and integrity fixtures. Start the server with `npm start` after setting the variables below. `GET /healthz` only checks HTTP process liveness. Google application default credentials are used when a cloud-backed route needs them.

| Variable | Meaning |
| --- | --- |
| ANDROID_PACKAGE | Exact production application ID, including capitalization |
| PUBSUB_SUBSCRIPTION | Full expected resource name, for example projects/PROJECT/subscriptions/play-rtdn |
| OIDC_AUDIENCE | Audience configured identically on the push subscription, scheduler and verifier, normally the canonical Cloud Run HTTPS base URL |
| PUSH_SERVICE_ACCOUNT | Exact verified service-account email expected in the Pub/Sub OIDC token |
| SCHEDULER_SERVICE_ACCOUNT | Separate verified service-account email for reconciliation |
| TOKEN_KEY_BASE64 | Base64 of 32 random bytes supplied as a Secret Manager version |
| PORT | Cloud Run injects this value. Locally the default is 8080. |

## Provisioning

1. Select a billed GCP project and a region appropriate for the publisher’s data residency policy. Enable Cloud Run, Artifact Registry, Firestore, Secret Manager, Cloud Scheduler, Pub/Sub, Play Integrity and the Google Play Android Developer API. Create the Firestore native-mode default database.
2. Create a dedicated Cloud Run runtime identity. Grant Firestore data access in the dedicated project, typically roles/datastore.user, and roles/secretmanager.secretAccessor on the token encryption secret alone. Keep deployment identities separate. In Play Console, grant the runtime identity the app-scoped financial/order read and order-management permissions required to read purchases and acknowledge them. Link Play Integrity to this project. Test both APIs with this identity.
3. Generate a 32-byte key into Secret Manager through a restricted operator channel, for example pipe `openssl rand -base64 32` into `gcloud secrets versions add authvault-token-key --data-file=-`. Retain a protected backup and pin the deployed secret version. Existing encrypted tokens require the original version. A rotation needs a maintenance migration that decrypts with the previous key and rewrites active records using the new key before cutover.
4. Build the backend Dockerfile into Artifact Registry and deploy that image digest on Cloud Run. Set the variables above, mount the secret as an environment variable, use the dedicated runtime service account and configure a maximum instance count. Accept authenticated app-layer requests at the public HTTPS endpoint. Client verification uses Play Integrity. Privileged paths verify signed Google OIDC bearer tokens with an exact audience and expected service-account email. The service exposes no deployment endpoint.
5. Create a Pub/Sub topic for RTDN. Give google-play-developer-notifications@system.gserviceaccount.com the topic publisher role on that topic. Configure its full topic name in Play Console and enable one-time product notifications. Create a push subscription targeting the service’s `/v1/rtdn` with its own OIDC identity and the configured audience. Grant the Pub/Sub service agent the token creation permission required for that identity. Set exponential retries, retention, a dead-letter topic and an alert for failed deliveries.
6. Configure an authenticated Scheduler POST with JSON body `{}` to `/v1/reconcile` every five minutes using the scheduler identity and audience. The worker handles up to fifty due records in each run. Monitor the age of the earliest due record and schedule more frequent runs or increase capacity before backlog approaches the acknowledgment deadline. Successfully verified purchases are rechecked daily. Failed acknowledgments and pending payments are retried after five minutes.
7. Configure Firestore TTL on the `expiry` field of collection groups `limits` and `purchases`. The former contains short-lived per-minute buckets. The latter uses expiry for abandoned leases for previously untracked tokens. Active records contain hashed token IDs and encrypted token material needed to call Play again. Revoked records discard the token and retain minimal state to prevent re-granting.
8. Set Android’s AUTHVAULT_VERIFY_URL to the exact HTTPS URL ending in /v1/verify. Use the same application ID and cloud project number on both sides.

## Verification, retention and cost

The Android and service request hash is URL-safe unpadded SHA-256 of package name, product ID and token joined by ASCII newlines. The server checks Play-recognized package, Play licensing, device integrity, token freshness and binding. It requests ProductPurchaseV2 using its own configured package, checks the product and eligibility, and acknowledges the product server-side. Firestore transaction leases serialize requests for a token. Authenticated full-void notifications persist terminal revocations and take precedence over in-flight updates.

Enable billing budgets, max instances and Google service quotas, and alert on high rates of 429/503, failed RTDN and the scheduler backlog. Application-level per-token and global rate limits bound verification operations; the public service and database can still incur costs handling traffic. Apply infrastructure-level request throttling for your traffic profile. Restrict logs and configure retention. Keep HTTP paths free of sensitive parameters. Do not enable request-body or outbound-URL logging of Google purchase requests. Define a support procedure and legal retention schedule for deletion requests.

Validate with a Play license tester on the internal track and the actual deployed service. Verify a purchase, duplicate and concurrent requests, acknowledgment retry, authenticated test push, refund notification, scheduler run and receipt restore. Inspect ledger state and billing metrics using token hashes only. Deployment needs owner authorization and billable resources.

[Play purchase API](https://developers.google.com/android-publisher/api-ref/rest/v3/purchases.productsv2/getproductpurchasev2) · [RTDN](https://developer.android.com/google/play/billing/rtdn-reference) · [Authenticated Pub/Sub push](https://cloud.google.com/pubsub/docs/authenticate-push-subscriptions)

### Local verification record

On November 30, 2026, local ESLint, TypeScript compilation and 13 Node tests passed, including a loopback HTTP run with a real request size limit, a missing webhook bearer token and the health endpoint. The locked production npm dependency audit reported zero known vulnerabilities at that time. The service used injected synthetic provider evidence in the tests. Cloud IAM, Firestore transaction behavior under production contention, authenticated Google push delivery and real Play acknowledgments still require a configured staging project.
