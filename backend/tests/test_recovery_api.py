import hashlib
import json
import os
import time
import unittest
from unittest.mock import patch

import boto3
from moto import mock_aws

from test_app import app, event
from recovery_backup import WEEK_MS


class RecoveryApiTest(unittest.TestCase):
    phone = "phone-primary"
    second = "phone-replacement"
    server = "server-current"
    former = "server-replaced"
    secret = "fixture-server-secret" * 3
    owner = {"accountId": "account-test", "tenantId": "tenant-test"}

    def setUp(self):
        cloud = mock_aws()
        cloud.start()
        self.addCleanup(cloud.stop)
        self.db = boto3.resource("dynamodb", region_name="us-east-1").create_table(
            TableName="test-recovery-data", BillingMode="PAY_PER_REQUEST",
            KeySchema=[{"AttributeName": "pk", "KeyType": "HASH"}, {"AttributeName": "sk", "KeyType": "RANGE"}],
            AttributeDefinitions=[{"AttributeName": "pk", "AttributeType": "S"}, {"AttributeName": "sk", "AttributeType": "S"}])
        for context in (patch.object(app, "table", self.db), patch.dict(os.environ, {"RECOVERY_BACKUP_ENABLED": "true"})):
            context.start()
            self.addCleanup(context.stop)
        self.put("USER#cognito-subject", "ACCOUNT", **self.owner)
        self.put("ACCOUNT#account-test", "METADATA", **self.owner, state="ACTIVE")
        self.put("ACCOUNT#account-test", "GREENHOUSE_PLAN", tenantId="tenant-test", revision=1, houses=[
            {"id": "phone-house"}, {"id": "server-house", "serverGreenhouseId": "server-host"},
            {"id": "removed-house", "removed": True}, {"id": "extra-house", "hostingGreenhouseId": "server-host"},
        ])
        for code in (self.phone, self.second):
            self.put(f"DEVICE#{code}", "METADATA", **self.owner, enabled=True, role="VIEWER_CLIENT")
        for code in (self.server, self.former):
            self.put(f"DEVICE#{code}", "METADATA", **self.owner, enabled=True, role="GREENHOUSE_SERVER",
                     greenhouseId="server-host", deviceSecretHash=hashlib.sha256(self.secret.encode()).hexdigest())
        self.put("GREENHOUSE#server-host", "METADATA", **self.owner, enabled=True, serverDeviceId=self.server)
        self.now = int(time.time()) * 1000

    def put(self, pk, sk, **fields):
        self.db.put_item(Item={"pk": pk, "sk": sk, **fields})

    def get(self, pk, sk):
        return self.db.get_item(Key={"pk": pk, "sk": sk}).get("Item", {})

    def call(self, action, *, house="phone-house", device=None, server=False, request=None, fresh=False, now=None):
        prefix = "/v1/device" if server else "/v1"
        req = event(f"{prefix}/recovery/{house}/{action}", "POST" if request is not None else "GET",
                    body=request, device_id=device or (self.server if server else self.phone))
        if server:
            req["headers"]["x-greenhouse-device-secret"] = self.secret
        else:
            req["requestContext"]["authorizer"]["jwt"]["claims"]["auth_time"] = self.now // 1000 if fresh else 1
        with patch("recovery_api.time.time", return_value=(self.now if now is None else now) / 1000):
            logged = app.handler(req, None)
        return logged["statusCode"], json.loads(logged["body"])

    def doc(self, revision=0, **options):
        return {"revision": revision, "setup": {"name": "Test greenhouse", "lengthFeet": 16.5, "widthFeet": 8,
                "fuel": "Kwh", "sensors": [{"id": "shelly:a", "name": "North", "model": "Shelly", "zone": "Upper"}]},
                "readings": [["shelly:a", self.now - 4_000, 61.1, 42.3]], **options}

    def test_offline_catchup_restore_and_expiry_leave_setup(self):
        self.assertEqual(self.call("status")[1], {"revision": 0, "lastSavedAtMs": None, "thisCollector": False})
        doc = self.doc(readings=[["shelly:a", self.now - WEEK_MS - 1, 40, 50], ["shelly:a", self.now - 1000, 61.1, 42.3]])
        self.assertEqual(self.call("save", request=doc)[1]["revision"], 1)
        restored = self.call("restore", device=self.second)[1]
        self.assertEqual(restored["setup"], doc["setup"])
        self.assertEqual(restored["readings"], [doc["readings"][1]])
        self.assertFalse(restored["thisCollector"])
        self.assertNotIn("setup", self.call("status")[1])
        self.assertEqual(self.call("save", request={**doc, "revision": 1})[1]["revision"], 1)
        self.assertEqual(self.call("save", request=doc)[0], 409)
        expired = self.call("restore", now=self.now + WEEK_MS)[1]
        self.assertEqual(expired["setup"], doc["setup"])
        self.assertEqual(expired["readings"], [])
        self.assertNotIn("expiresAt", self.get("RECOVERY#account-test", "RECOVERY_SETUP#phone-house"))
        self.assertIn("expiresAt", self.get("RECOVERY#account-test", "RECOVERY_READINGS#phone-house"))

    def test_other_phones_cannot_overwrite_without_owner_confirmation(self):
        self.assertEqual(self.call("save", request=self.doc())[0], 200)
        self.assertEqual(self.call("save", request=self.doc(1), device=self.second, fresh=True)[0], 409)
        self.assertEqual(self.call("save", request=self.doc(1, takeOver=True), device=self.second)[0], 409)
        self.assertEqual(self.call("save", request=self.doc(1, takeOver=True), device=self.second, fresh=True)[0], 200)
        self.assertEqual(self.call("save", request=self.doc(2))[0], 409)

    def test_server_pairing_and_tenant_scoping(self):
        self.assertEqual(self.call("save", house="server-house", request=self.doc())[0], 403)
        self.assertEqual(self.call("save", house="phone-house", server=True, request=self.doc())[0], 403)
        self.assertEqual(self.call("save", house="server-house", server=True, request=self.doc())[0], 200)
        self.assertEqual(self.call("restore", house="server-house", server=True, device=self.former)[0], 403)
        self.assertEqual(self.call("restore", house="removed-house")[0], 403)
        self.assertEqual(self.call("save", house="extra-house", server=True, request=self.doc())[0], 200)
        self.put("USER#cognito-subject", "ACCOUNT", accountId="foreign", tenantId="tenant-foreign")
        self.put("ACCOUNT#foreign", "METADATA", accountId="foreign", tenantId="tenant-foreign", state="ACTIVE")
        self.assertEqual(self.call("restore")[0], 403)

    def test_blank_old_release_and_credentials_are_rejected(self):
        with patch.dict(os.environ, {"RECOVERY_BACKUP_ENABLED": "false"}):
            self.assertEqual(self.call("status")[0], 404)
        bad = self.doc()
        bad["setup"]["goveeApiKey"] = "never-included"
        self.assertEqual(self.call("save", request=bad)[0], 400)
        self.assertEqual(self.call("restore")[0], 404)

    def test_removing_house_also_deletes_recovery(self):
        self.assertEqual(self.call("save", request=self.doc())[0], 200)
        key = "RECOVERY#account-test"
        self.assertTrue(self.get(key, "RECOVERY_SETUP#phone-house"))
        request = event("/v1/greenhouse-plan/remove", "POST", body={"houseId": "phone-house"}, device_id=self.phone)
        self.assertEqual(app.handler(request, None)["statusCode"], 200)
        self.assertFalse(self.get(key, "RECOVERY_SETUP#phone-house"))
        self.assertFalse(self.get(key, "RECOVERY_READINGS#phone-house"))
