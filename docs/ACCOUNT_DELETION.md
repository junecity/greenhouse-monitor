# Greenhouse Studio • deletion release and recovery

Junecity LLC · andre@junecity.studio · 2026-12-28

## Release boundary

The owner authorized three read-only pages on the existing greenhouse-monitor-dev stack (live Android service). The links are public. Email requests go to andre@junecity.studio for manual verification. The self-service deletion worker and authenticated deletion features below remain undeployed. No DNS, website, Play publication or customer data changes.

Use scripts/add-public-pages.py with the authorized stack's original get-template JSON and an output filename to overlay only these three routes. Preserve the original template, stack parameters and existing restricted role. The overlay has no customer data permissions. Keep this overlay in future updates until the self-service replacement also includes the policy. Verify with:

```bash
python3 scripts/check-deletion-links.py --stack greenhouse-monitor-dev --environment dev --region us-east-1 --profile greenhouse-dev --email-pages
```

The live deployment returned HTTP 200 for all three pages at both test sizes. Mail delivery, identity review and manual request fulfillment are separate operational checks. For rollback remove only the overlay resources using a reviewed change set and retain any submitted support requests. AWS readback in us-east-1 found greenhouse-monitor-dev serving existing installations, no isolated greenhouse-monitor-stg, no deletion outputs and camera archive disabled on dev. Never use customer records to test cleanup. The release helper supplies the approved address. The bare SAM default keeps acceptance closed. Verify inbox delivery and support coverage, operational alarms, timing and retention wording with the owner before release.

Started in the separate codex/aws-account-deletion worktree. The older codex/shelly-wifi-history was 2.50.12 (133). The newest recoverable Android source was 2d35ac4, 2.50.14 (135). Recovered 2.50.15 (136) as d3c7de2 using the compact text change and signed APK as upgrade reference. Candidate 2.50.16 (137) keeps studio.junecity.greenhouse. Under Settings → General → Account and privacy or from onboarding, use a viewer or a phone without enrollment. Paired servers have help links. Log out stays independent. Android creates accounts with email and password, confirms email, and uses Cognito SRP. Select the username/password signup option. The browser OAuth client and Play billing do not add Android signup methods.

## Access and ownership

The SAM Api stage and ApiUrl remain the base. GET /delete-account and /delete-data render without authentication. Both link to the same stage, use inline nonce-bound resources and require no main website. POST /privacy/{action} accepts list, review and confirm using the existing pool through a separate JWT authorizer. The original Android audience stays on normal app routes. Browser uses exact callbacks, public code client, PKCE S256, state, nonce and a fresh login. Gateway verifies signature/issuer/expiry/audience. The handler verifies access type, scope, immutable subject, enabled state, auth time (five minutes), client and token ID. Never use a device credential or email as deletion authority. POST /privacy-status takes a separate 256-bit receipt bearer and gives only status. No customer lookups by email. Keep the receipt out of logs, analytics, URLs, tickets and screenshots.

domain.account_bootstrap_records assigns one subject to one account and one tenant. Pairing shares access through devices, not independent joint ownership. The worker stops on conflicting membership or tenant ownership before deleting media. Resolve inconsistencies offline without transferring another person's data. Registration without bootstrap needs only the subject fence. Selection is limited to 1–25 clips, reviewed against current house metadata and selected IDs. No separate thumbnail store exists. Sensor and alert rows support monitoring and recovery across devices without a reliable per-observation erase boundary. They are included in whole-account deletion only.

## Inventory and checks

| Store and owner | Action, boundary and evidence |
|---|---|
| Cognito subject, app sessions | Fence USER/ACCOUNT and ACCOUNT/METADATA atomically with queued work. Sign out, disable, verify immutable subject, delete and verify absence. Stale bootstrap, missing onboarding and new subject tested. |
| ApplicationTable and indexes | Sweep account metadata, settings, plans, entitlement, Play links, paired devices, pairing codes, stream sessions, house backups, readings, alerts, deliveries, device generations, Wi-Fi registry and connections, recovery setup/history. Strong scans repeat until clean. GSI updates propagate asynchronously. Test stale heartbeat, separate account, shared access and ambiguous membership. |
| Camera archive | Tenant prefix for account, exact key for selection. Remove versions and delete markers, check again after 240 seconds for outstanding signed URLs. Seven-day recording flag fences uploads. Recording request and command metadata handled with selection. Synthetic dual-version test includes a late upload and remaining readable object. Verify actual playback in staging. |
| Kinesis signaling | Recheck house ownership and remove its signaling channel. Verify disappearance on retry. Existing peer connections, offline copies and independent physical sensors require separate device checks. No hardware commands. |
| Privacy ledger | Five-minute reviews, durable queue and lock until success, 30-day completion receipts, one-hour subject fence, 37-day receipt hash and time for recovery. DynamoDB TTL is asynchronous. Operations must investigate pending jobs and alarm delivery. No raw receipt in the table. |
| Database and logs | Application PITR up to 35 days. Privacy Lambda and API access logs 30 days, administrator security audit default 365 days. Verify overrides, external backups, processor retention, audit exceptions, message queues and any exports before publishing. Keep restored data offline until reconciliation. |
| Google Play and messages | Remove internal account purchase mappings. Google manages purchase records and recurring charges. Manage subscriptions separately. Delivered messages, exported files, downloads, local recordings and phone caches can remain. Clear storage per device. Stale credentials cannot upload. Check offline devices and reopened paired viewers on physical phones. |

The minute worker uses revision checks and serialized execution. Watch Errors, throttles and queue age. Inspect only restricted ledger keys and phase. Resolve role failures, ownership conflicts and unbounded inventory before resuming. An unusually large inventory can hit the DynamoDB 400 KB item limit. Load-test long archives, scans and Lambda timeouts before opening access. Completion requires a terminal checkpoint. No guarantees of instant removal from backups or third parties.

## Validation

From this worktree with the existing Android configuration, AWS CLI v2, SAM CLI, JDK 17, Android SDK, Chrome, Python 3.13 and a disposable emulator:

```bash
python3 -m pip install -r backend/requirements-dev.txt -r backend/src/requirements.txt playwright
AWS_ACCESS_KEY_ID=testing AWS_SECRET_ACCESS_KEY=testing AWS_DEFAULT_REGION=us-east-1 AWS_EC2_METADATA_DISABLED=true python3 -m unittest discover -s backend/tests
python3 scripts/test-privacy-browser.py
sam validate --lint --template-file infrastructure/template.yaml --region us-east-1
sam build --template-file infrastructure/template.yaml
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e class studio.junecity.greenhouse.ui.AccountPrivacyTest,studio.junecity.greenhouse.cloud.PrivacyServiceTest studio.junecity.greenhouse.test/androidx.test.runner.AndroidJUnitRunner
```

Local checks passed 183 backend tests, 245 JVM tests, lint, both APK builds, SAM validation/build, upgrade installation over the signed 2.50.15 APK, and two Android instrumentation tests including cancel and single-clip submission. Chrome exercised both pages at 360 and 1280 px with all outside traffic blocked. AWS, tokens and sign-in were simulated. Android used intercepted HTTP. Real Cognito, browser cross-origin token exchange, Lambda permissions, Cognito recovery, real camera playback, customer device caches and billing redelivery still require isolated testing.

## Deployment and verification

A separate, existing dedicated stack with enabled test archive and synthetic customers is required by this release helper. Provision and authorize that environment first. Verify the dedicated CloudFormation role against infrastructure/deployment-bootstrap.yaml, including managed login branding, worker IAM roles, scheduled invocations, alarming, restricted ledger and version deletion. Resolve missing privileges through owner review. Never expand dev permissions or use the shared portal. Supply the approved role ARN and bucket through the environment.

```bash
export AWS_PROFILE=greenhouse-stg AWS_REGION=us-east-1 PRIVACY_ENV=stg
export ISOLATED_SYNTHETIC_ONLY=yes PRIVACY_SUPPORT=andre@junecity.studio
bash scripts/privacy-release.sh prepare
aws cloudformation describe-change-set --stack-name greenhouse-monitor-stg --change-set-name "$REVIEWED_CHANGESET_ARN" --region "$AWS_REGION" --profile "$AWS_PROFILE" --query 'Changes[].ResourceChange.[Action,LogicalResourceId,Replacement]'
bash scripts/privacy-release.sh execute "$REVIEWED_CHANGESET_ARN"
bash scripts/privacy-release.sh verify
python3 scripts/check-deletion-links.py --stack greenhouse-monitor-stg --environment stg --region us-east-1 --profile greenhouse-stg
```

Set PRIVACY_EXECUTION_ROLE and PRIVACY_ARTIFACT_BUCKET before prepare. Set REVIEWED_CHANGESET_ARN to the exact ARN from prepare. Inspect processed template and parameters before execute. Reject replacement of the API, stage, Android client, pool, bucket, table, billing settings or unrelated stacks. Verify the generated regional URL, user pool login domain and callback origin, stage route protection and existing Android sign-in. Recheck external API routes after every OpenAPI update. For a future custom mapping review PrivacyBaseOverride, both exact callbacks, Android base and the link checker's host allowlist together. No DNS changes are included.

With synthetic subscriptions and recordings, test both clients on separate accounts, cancel, stale sign-in, replay, clip playback, full account with an independent viewer, retry after denied storage access, reconnection, billing and re-registration. Verify physical machines receive no commands. Inspect DynamoDB including indexes, S3 versions, receipt, pool and Kinesis. Exercise alarm delivery. Do not use staging links for Play. After production authorization repeat the verification against the existing approved production stack and run both journeys before answering Yes to selective deletion.

## Rollback and restore

Close intake with empty PrivacySupportEmail while preserving receipt lookup, worker, alarm, identity fences, upload checks and retained ledger. Drain queued work. Roll forward the affected handlers from reviewed immutable packages. Never restore a deleted identity, remove a lock manually or revert to unfenced bootstrap. Freeze writes during recovery. Keep the original ledger outside the restored application table. Run the gate with the actual recovery timestamp:

```bash
AWS_PROFILE=greenhouse-stg AWS_DEFAULT_REGION=us-east-1 python3 scripts/check-privacy-restore.py --environment stg --restored-at "$RESTORE_EPOCH"
```

Reject missing ledger coverage, pending work or a snapshot predating a completion. Select a newer clean recovery point or reconcile isolated records under owner review. Verify subject mappings, clip flags, media absence and billing before reconnecting. Never put an unchecked restore online.

References: [Play account deletion](https://support.google.com/googleplay/android-developer/answer/13327111?hl=en), [User data](https://support.google.com/googleplay/android-developer/answer/10144311?hl=en), [subscriptions](https://developer.android.com/google/play/billing/manage-purchases), [HTTP API](https://docs.aws.amazon.com/apigateway/latest/developerguide/http-api-custom-domain-names.html), [PKCE](https://docs.aws.amazon.com/cognito/latest/developerguide/using-pkce-in-authorization-code.html), [outputs](https://docs.aws.amazon.com/AWSCloudFormation/latest/UserGuide/outputs-section-structure.html).
