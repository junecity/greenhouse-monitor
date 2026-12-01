import json
import os
import pathlib
import sys
import time
import unittest
from types import SimpleNamespace
from unittest.mock import Mock, patch

os.environ.setdefault("AWS_ACCESS_KEY_ID", "test")
os.environ.setdefault("AWS_SECRET_ACCESS_KEY", "test")
os.environ.setdefault("AWS_DEFAULT_REGION", "us-east-1")
os.environ.setdefault("AWS_EC2_METADATA_DISABLED", "true")
os.environ.setdefault("TABLE_NAME", "greenhouse-test")
sys.path.insert(0, str(pathlib.Path(__file__).parents[1] / "src"))

import admin_api


def event(path="/admin/v1/dashboard", method="GET", role="Owner", exp=None, body=None, query=None, stage=None):
    claims = {
        "sub": "admin-subject", "email": "owner@example.test",
        "cognito:groups": role, "exp": str(exp or int(time.time()) + 300),
    }
    return {
        "rawPath": path,
        "body": json.dumps(body) if body is not None else None,
        "queryStringParameters": query,
        "requestContext": {
            "stage": stage,
            "requestId": "request-1", "http": {"method": method},
            "authorizer": {"jwt": {"claims": claims}},
        },
    }


class FakeClient:
    def __init__(self, table):
        self.table = table
        self.transactions = []
        self.batch_reads = []

    def batch_get_item(self, RequestItems):
        request = RequestItems[self.table.name]
        self.batch_reads.append(request)
        found = [self.table.get_item(key)["Item"] for key in request["Keys"]
                 if (key["pk"], key["sk"]) in self.table.items]
        return {"Responses": {self.table.name: found}}

    def transact_write_items(self, **kwargs):
        self.transactions.append(kwargs["TransactItems"])


class FakeTable:
    name = "greenhouse-test"

    def __init__(self, items=None):
        self.items = items or {}
        self.query_items = []
        self.updates = []
        self.puts = []
        self.meta = SimpleNamespace(client=FakeClient(self))

    def get_item(self, Key, **_kwargs):
        item = self.items.get((Key["pk"], Key["sk"]))
        return {"Item": item} if item else {}

    def query(self, **_kwargs):
        return {"Items": self.query_items}

    def update_item(self, **kwargs):
        self.updates.append(kwargs)
        return {}

    def put_item(self, **kwargs):
        self.puts.append(kwargs["Item"])
        return {}


class AdminAuthorizationTests(unittest.TestCase):
    def test_cors_preflight_does_not_require_admin_claims(self):
        preflight = event(method="OPTIONS")
        preflight["requestContext"].pop("authorizer")
        result = admin_api.handler(preflight, SimpleNamespace(aws_request_id="request"))
        self.assertEqual(204, result["statusCode"])

    def test_owner_group_is_accepted(self):
        principal = admin_api.admin_principal_from(event())
        self.assertEqual("Owner", principal.role)
        self.assertEqual("admin-subject", principal.subject)

    def test_missing_admin_group_is_denied(self):
        with self.assertRaisesRegex(admin_api.AdminAccessDenied, "administrator_role_required"):
            admin_api.admin_principal_from(event(role="Customer"))

    def test_expired_session_is_denied(self):
        with self.assertRaisesRegex(admin_api.AdminAccessDenied, "session_expired"):
            admin_api.admin_principal_from(event(exp=1), now=2)

    def test_read_only_cannot_mutate_customer(self):
        principal = admin_api.AdminPrincipal("sub", "read@example.test", "ReadOnly")
        with self.assertRaisesRegex(admin_api.AdminAccessDenied, "insufficient_role"):
            admin_api.set_customer_state(principal, "account-12345678", "SUSPENDED", "request")


class AdminDataTests(unittest.TestCase):
    def setUp(self):
        self.previous = admin_api.table
        self.fake = FakeTable({
            ("ACCOUNT#account-12345678", "METADATA"): {
                "accountId": "account-12345678", "tenantId": "tenant-12345678",
                "cognitoSubject": "customer-sub", "state": "ACTIVE", "createdAt": 1700000000,
            },
            ("ACCOUNT#account-12345678", "ENTITLEMENT"): {
                "accountId": "account-12345678", "tenantId": "tenant-12345678",
                "plan": "FREE", "state": "ACTIVE", "source": "NONE", "features": [],
            },
            ("DEVICE#server-12345678", "METADATA"): {
                "deviceId": "server-12345678", "accountId": "account-12345678",
                "tenantId": "tenant-12345678", "role": "GREENHOUSE_SERVER", "enabled": True,
                "createdAt": 1700000000,
            },
        })
        admin_api.table = self.fake

    def tearDown(self):
        admin_api.table = self.previous

    def test_customer_search_uses_real_records(self):
        accounts = [{
            "accountId": "account-12345678", "tenantId": "tenant-12345678",
            "cognitoSubject": "customer-sub",
            "displayName": "June Garden", "email": "june@example.test",
            "state": "ACTIVE", "createdAt": 1700000000,
        }]
        with patch.object(admin_api, "entity_items", return_value=accounts), \
             patch.object(admin_api, "customer_identities", return_value=[{"subject": "customer-sub", "enabled": True}]):
            result = admin_api.list_customers("garden")
        self.assertEqual(1, result["count"])
        self.assertEqual("account-12345678", result["customers"][0]["accountId"])

    def test_customer_directory_merges_missing_identity_fields_from_cognito(self):
        accounts = [{
            "accountId": "account-12345678", "tenantId": "tenant-12345678",
            "cognitoSubject": "customer-sub", "state": "ACTIVE", "createdAt": 1700000000,
        }]
        identity = {
            "subject": "customer-sub", "email": "notify@junecity.com",
            "displayName": "June City", "enabled": True,
        }
        with patch.object(admin_api, "entity_items", return_value=accounts), \
             patch.object(admin_api, "customer_identities", return_value=[identity]):
            result = admin_api.list_customers("notify@junecity.com")

        self.assertEqual(1, result["count"])
        self.assertEqual("notify@junecity.com", result["customers"][0]["email"])
        self.assertEqual("June City", result["customers"][0]["displayName"])

    def test_customer_directory_excludes_incomplete_registration_until_bootstrap(self):
        identity = {
            "subject": "pending-subject", "email": "pending@example.test",
            "displayName": None, "enabled": True, "status": "CONFIRMED", "createdAt": 1700000000,
        }
        with patch.object(admin_api, "entity_items", return_value=[]), \
             patch.object(admin_api, "customer_identities", return_value=[identity]):
            result = admin_api.list_customers("pending@example.test")

        self.assertEqual(0, result["count"])

    def test_customer_directory_excludes_anonymous_legacy_account_shells(self):
        accounts = [
            {"accountId": "account-orphan", "tenantId": "tenant-orphan", "createdAt": 1700000001},
            {"accountId": "account-stale", "tenantId": "tenant-stale", "cognitoSubject": "deleted-subject", "createdAt": 1700000002},
            {"accountId": "account-real", "tenantId": "tenant-real", "cognitoSubject": "real-subject", "email": "notify@junecity.com", "createdAt": 1700000000},
        ]
        with patch.object(admin_api, "entity_items", return_value=accounts), \
             patch.object(admin_api, "customer_identities", return_value=[{"subject": "real-subject", "enabled": True}]):
            result = admin_api.list_customers("")

        self.assertEqual(1, result["count"])
        self.assertEqual("account-real", result["customers"][0]["accountId"])

    def test_customer_directory_excludes_disabled_incomplete_registration(self):
        identity = {
            "subject": "disabled-subject", "email": "old@example.test",
            "displayName": None, "enabled": False, "status": "CONFIRMED", "createdAt": 1700000000,
        }
        with patch.object(admin_api, "entity_items", return_value=[]), \
             patch.object(admin_api, "customer_identities", return_value=[identity]):
            result = admin_api.list_customers("")

        self.assertEqual(0, result["count"])

    def test_dashboard_does_not_count_anonymous_account_shells_as_customers(self):
        now = int(time.time())
        data = {
            "ACCOUNT": [
                {"accountId": "account-orphan", "state": "ACTIVE", "createdAt": now},
                {"accountId": "account-real", "cognitoSubject": "real-subject", "state": "ACTIVE", "createdAt": now},
            ],
            "DEVICE": [],
            "ENTITLEMENT": [
                {"accountId": "account-orphan", "plan": "FREE", "state": "ACTIVE", "createdAt": now},
                {"accountId": "account-real", "plan": "FREE", "state": "ACTIVE", "createdAt": now},
            ],
            "STREAM_SESSION": [],
        }
        with patch.object(admin_api, "entity_items", side_effect=lambda value: data[value]), \
             patch.object(admin_api, "customer_identities", return_value=[{"subject": "real-subject", "enabled": True, "createdAt": now}]), \
             patch.object(admin_api, "cost_snapshot", return_value={"status": "UNAVAILABLE"}), \
             patch.object(admin_api, "operation_alarms", return_value=[]):
            result = admin_api.dashboard()

        self.assertEqual(1, result["metrics"]["totalCustomers"])
        self.assertEqual(1, result["metrics"]["activeCustomers"])
        self.assertEqual(1, result["metrics"]["freeAccounts"])
        self.assertEqual({"ACCOUNT#account-real"},
                         {key["pk"] for key in self.fake.meta.client.batch_reads[0]["Keys"]})

    def test_dashboard_counts_paid_slots_and_recording_memberships_separately_from_test_plans(self):
        now = 1700000000000
        customers = [{"tenantId": "tenant", "accountId": str(i)} for i in range(51)]
        plan = {"sk": "GREENHOUSE_PLAN", "tenantId": "tenant", "testPurchase": False, "checkedAt": 99,
                "paidThroughEpochMs": now + 1, "productId": "greenhouse_extra_3", "renews": False}
        storage = {"sk": "CAMERA_STORAGE", "testPurchase": False, "checkedAt": 99, "paidThrough": now // 1000 + 1}
        for ident, row in [(0, plan), (0, storage), (1, dict(plan, testPurchase=True, renews=True)),
                           (2, dict(storage, testPurchase=True)), (3, dict(plan, paidThroughEpochMs=now)),
                           (4, dict(storage, paidThrough=now // 1000)), (5, dict(plan, productId="camera_storage_monthly")),
                           (6, dict(plan, tenantId="different")), (7, dict(plan, checkedAt=None)),
                           (8, dict(plan, testPurchase=None)), (51, storage)]:
            pk = f"ACCOUNT#{ident}"
            self.fake.items[pk, row["sk"]] = dict(row, pk=pk, purchaseToken="secret")
        result = admin_api.billing_counts(customers, now)
        self.assertEqual({"production": {"greenhouseAccounts": 1, "extraSlots": 3, "endingGreenhousePlans": 1, "recordingAccounts": 1},
                          "licenseTest": {"greenhouseAccounts": 1, "extraSlots": 3, "endingGreenhousePlans": 0, "recordingAccounts": 1}}, result)
        self.assertEqual([100, 2], [len(batch["Keys"]) for batch in self.fake.meta.client.batch_reads])
        self.assertNotIn("purchaseToken", self.fake.meta.client.batch_reads[0]["ProjectionExpression"])

    def test_subscription_endpoint_projects_current_and_ended_plans_without_tokens(self):
        now = int(time.time())
        accounts = [
            {"accountId": "customer", "tenantId": "tenant", "cognitoSubject": "subject"},
            {"accountId": "orphan", "tenantId": "tenant"},
        ]
        greenhouse = {"pk": "ACCOUNT#customer", "sk": "GREENHOUSE_PLAN", "tenantId": "tenant",
                      "productId": "greenhouse_extra_2", "paidThroughEpochMs": (now + 3600) * 1000,
                      "renews": False, "testPurchase": False, "checkedAt": now, "purchaseToken": "secret"}
        recording = {"pk": "ACCOUNT#customer", "sk": "CAMERA_STORAGE", "paidThrough": 0,
                     "testPurchase": True, "checkedAt": now - 1, "purchaseToken": "secret"}
        for item in (greenhouse, recording, dict(recording, pk="ACCOUNT#orphan")):
            self.fake.items[item["pk"], item["sk"]] = item
        with patch.object(admin_api, "entity_items", side_effect=lambda kind: accounts if kind == "ACCOUNT" else []), \
             patch.object(admin_api, "customer_identities", return_value=[{"subject": "subject", "displayName": "North Farm"}]):
            result = admin_api.handler(event("/admin/v1/subscriptions", role="ReadOnly"), SimpleNamespace())
        self.assertEqual(200, result["statusCode"])
        self.assertNotIn("secret", result["body"])
        data = json.loads(result["body"])
        self.assertEqual(["Ending", "Ended"], [item["state"] for item in data["addOns"]])
        self.assertEqual(["North Farm", "North Farm"], [item["customerName"] for item in data["addOns"]])
        self.assertEqual(2, data["billing"]["production"]["extraSlots"])
        self.assertEqual(0, data["billing"]["licenseTest"]["recordingAccounts"])

    def test_unprocessed_billing_rows_are_retried_and_partial_totals_never_display(self):
        customers = [{"tenantId": "tenant", "accountId": "a"}]
        pending = {self.fake.name: {"Keys": [{"pk": "ACCOUNT#a", "sk": "CAMERA_STORAGE"}]}}
        partial = {"Responses": {}, "UnprocessedKeys": pending}
        complete = {"Responses": {self.fake.name: [{"pk": "ACCOUNT#a", "sk": "CAMERA_STORAGE", "testPurchase": False,
                                                    "checkedAt": 1, "paidThrough": 20}]}}
        with patch.object(self.fake.meta.client, "batch_get_item", side_effect=[partial, complete]) as get, \
             patch.object(admin_api.time, "sleep"):
            self.assertEqual(1, admin_api.billing_counts(customers, 19000)["production"]["recordingAccounts"])
            self.assertEqual({"RequestItems": pending}, get.call_args.kwargs)
        with patch.object(self.fake.meta.client, "batch_get_item", return_value=partial), patch.object(admin_api.time, "sleep"):
            self.assertIsNone(admin_api.billing_counts(customers, 19000))

    def test_pending_customer_detail_has_no_privileged_account_controls(self):
        identity = {
            "subject": "pending-subject", "email": "pending@example.test",
            "displayName": None, "enabled": True, "status": "CONFIRMED", "createdAt": 1700000000,
        }
        with patch.object(admin_api, "customer_identities", return_value=[identity]):
            result = admin_api.customer_detail("registration-pending-subject")

        self.assertFalse(result["setupComplete"])
        self.assertEqual("NOT_STARTED", result["entitlement"]["plan"])
        self.assertEqual([], result["devices"])

    def test_dashboard_counts_only_backend_records(self):
        now = int(time.time())
        data = {
            "ACCOUNT": [{"accountId": "a", "cognitoSubject": "customer-sub", "state": "ACTIVE", "createdAt": now}],
            "DEVICE": [{
                "deviceId": "d", "accountId": "a", "role": "GREENHOUSE_SERVER", "enabled": True,
                "lastHeartbeat": now, "sensorCount": 4, "createdAt": now,
            }],
            "ENTITLEMENT": [{
                "accountId": "a", "plan": "PREMIUM", "state": "ACTIVE",
                "source": "GOOGLE_PLAY_VERIFIED", "verifiedAt": now,
            }],
            "STREAM_SESSION": [{"state": "REQUESTED", "expiresAt": now + 60}],
        }
        with patch.object(admin_api, "entity_items", side_effect=lambda value: data[value]), \
             patch.object(admin_api, "customer_identities", return_value=[{"subject": "customer-sub", "enabled": True, "createdAt": now}]), \
             patch.object(admin_api, "cost_snapshot", return_value={"status": "UNAVAILABLE"}), \
             patch.object(admin_api, "operation_alarms", return_value=[]):
            result = admin_api.dashboard()
        self.assertEqual(1, result["metrics"]["totalCustomers"])
        self.assertEqual(1, result["metrics"]["premiumSubscribers"])
        self.assertEqual(4, result["metrics"]["connectedSensors"])
        self.assertEqual(1, result["metrics"]["activeCameraSessions"])

    def test_customer_groups_servers_under_greenhouses_and_reports_revocation(self):
        self.fake.query_items = [{
            "pk": "ACCOUNT#account-12345678", "sk": "DEVICE#server-12345678",
            "deviceId": "server-12345678", "accountId": "account-12345678",
            "tenantId": "tenant-12345678", "role": "GREENHOUSE_SERVER",
            "greenhouseId": "greenhouse-12345678", "enabled": False,
            "createdAt": 1700000000,
        }]
        self.fake.items[("DEVICE#server-12345678", "METADATA")]["enabled"] = False
        self.fake.items[("DEVICE#server-12345678", "METADATA")]["greenhouseId"] = "greenhouse-12345678"
        self.fake.items[("GREENHOUSE#greenhouse-12345678", "METADATA")] = {
            "greenhouseId": "greenhouse-12345678", "accountId": "account-12345678",
            "tenantId": "tenant-12345678", "name": "North House",
            "serverDeviceId": "server-12345678", "enabled": True,
            "createdAt": 1700000000,
        }
        self.fake.items[("GREENHOUSE#greenhouse-12345678", "BACKUP")] = {
            "greenhouseId": "greenhouse-12345678", "accountId": "account-12345678",
            "tenantId": "tenant-12345678", "updatedAt": 1700000300,
            "backupJson": "never include setup or readings in admin responses",
        }
        self.fake.query_items.append({"sk": "GREENHOUSE_PLAN", "tenantId": "tenant-12345678", "houses": [
            {"id": "phone-only-house", "name": "Phone-only house"},
            {"id": "recovery-house", "name": "Recovery house"},
            {"id": "removed-house", "name": "Removed house", "removed": True},
        ]})
        self.fake.items[("RECOVERY#account-12345678", "RECOVERY_SETUP#recovery-house")] = {
            "accountId": "account-12345678", "tenantId": "tenant-12345678",
            "houseId": "recovery-house", "savedAtMs": 1700000350123, "setupJson": "private",
        }
        self.fake.items[("RECOVERY#account-12345678", "RECOVERY_SETUP#phone-only-house")] = {
            "accountId": "account-12345678", "tenantId": "wrong-owner",
            "houseId": "phone-only-house", "savedAtMs": 1700000350123,
        }

        result = admin_api.customer_detail("account-12345678")

        self.assertEqual(1, len(result["greenhouses"]))
        self.assertEqual("server-12345678", result["greenhouses"][0]["serverDeviceId"])
        self.assertFalse(result["greenhouses"][0]["enabled"])
        self.assertEqual(result["backups"], [
            {"greenhouseId": "greenhouse-12345678", "name": "North House", "mode": "SERVER_SNAPSHOT", "lastSavedAt": 1700000300},
            {"greenhouseId": "phone-only-house", "name": "Phone-only house", "mode": "PHONE_ONLY", "lastSavedAt": None},
            {"greenhouseId": "recovery-house", "name": "Recovery house", "mode": "CLOUD_RECOVERY", "lastSavedAt": 1700000350},
        ])
        self.assertNotIn("backupJson", json.dumps(result))
        self.assertNotIn("setupJson", json.dumps(result))

    def test_support_can_revoke_device_but_cannot_grant_premium(self):
        principal = admin_api.AdminPrincipal("support", "support@example.test", "Support")
        result = admin_api.revoke_device(principal, "server-12345678", "request")
        self.assertFalse(result["enabled"])
        transaction = self.fake.meta.client.transactions[0]
        self.assertEqual(2, len(transaction))
        self.assertEqual("DEVICE#server-12345678", transaction[0]["Update"]["Key"]["pk"])
        self.assertEqual(False, transaction[0]["Update"]["ExpressionAttributeValues"][":enabled"])
        self.assertEqual("DEVICE_SESSION_REVOKED", self.fake.puts[0]["action"])
        with self.assertRaisesRegex(admin_api.AdminAccessDenied, "insufficient_role"):
            admin_api.set_complimentary(principal, "account-12345678", None, "request")

    def test_owner_suspension_updates_identity_and_account(self):
        principal = admin_api.AdminPrincipal("owner", "owner@example.test", "Owner")
        with patch.object(admin_api, "CUSTOMER_USER_POOL_ID", "pool"), \
             patch.object(admin_api.cognito, "admin_disable_user") as disable:
            result = admin_api.set_customer_state(principal, "account-12345678", "SUSPENDED", "request")
        self.assertEqual("SUSPENDED", result["state"])
        disable.assert_called_once_with(UserPoolId="pool", Username="customer-sub")
        self.assertEqual("CUSTOMER_STATE_CHANGED", self.fake.puts[0]["action"])

    def test_google_play_entitlement_cannot_be_overwritten_by_complimentary(self):
        self.fake.items[("ACCOUNT#account-12345678", "ENTITLEMENT")].update({
            "plan": "PREMIUM", "source": "GOOGLE_PLAY_VERIFIED",
        })
        principal = admin_api.AdminPrincipal("owner", "owner@example.test", "Owner")
        with self.assertRaisesRegex(admin_api.AdminConflict, "google_play_subscription_is_authoritative"):
            admin_api.set_complimentary(principal, "account-12345678", None, "request")

    def test_video_override_is_separate_from_google_play_billing(self):
        self.fake.items[("ACCOUNT#account-12345678", "ENTITLEMENT")].update({
            "plan": "PREMIUM", "source": "GOOGLE_PLAY_VERIFIED", "features": ["REMOTE_LIVE_VIDEO"],
        })
        principal = admin_api.AdminPrincipal("owner", "owner@example.test", "Owner")
        admin_api.set_video_access(principal, "account-12345678", "DISABLED", None, "testing", "request")

        update = self.fake.updates[0]
        self.assertIn("videoAccessOverride", update["UpdateExpression"])
        self.assertNotIn("plan=", update["UpdateExpression"])
        self.assertEqual("DISABLED", update["ExpressionAttributeValues"][":mode"])
        self.assertEqual("VIDEO_ACCESS_OVERRIDE_CHANGED", self.fake.puts[0]["action"])

    def test_handler_returns_secure_headers_and_role(self):
        result = admin_api.handler(event("/admin/v1/session"), SimpleNamespace(aws_request_id="request"))
        self.assertEqual(200, result["statusCode"])
        self.assertEqual("DENY", result["headers"]["x-frame-options"])
        self.assertEqual("Owner", json.loads(result["body"])["role"])

    def test_live_stage_prefix_is_removed_before_admin_routing(self):
        result = admin_api.handler(
            event("/dev/admin/v1/session", stage="dev"),
            SimpleNamespace(aws_request_id="request"),
        )

        self.assertEqual(200, result["statusCode"])
        self.assertEqual("Owner", json.loads(result["body"])["role"])


if __name__ == "__main__":
    unittest.main()
