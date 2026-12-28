"""In-memory customer pool, real boto3 serialization and moto tables/S3. No live credentials."""
import json
import os
import time
import unittest
from types import SimpleNamespace
from unittest.mock import Mock, patch

import boto3
from botocore.exceptions import ClientError
from moto import mock_aws
from test_app import app, event
from domain import account_bootstrap_records, AccessDenied
from privacy_api import handle, handler, digest, read, CONFIRM_WINDOW
from privacy_worker import advance, DRAIN_SECONDS, belongs
from sensor_temperature import enrollment_key

ENV = dict(TABLE_NAME="privacy-synthetic", PRIVACY_TABLE="privacy-ledger", ENVIRONMENT_NAME="dev",
           PRIVACY_BASE="https://fixture.invalid/dev", PRIVACY_SUPPORT="andre@junecity.studio",
           LOGIN_ORIGIN="https://login.invalid", WEB_CLIENT="privacy-web", ANDROID_CLIENT="android",
           POOL_ID="us-east-1_test", POOL_ISSUER="https://cognito-idp.us-east-1.amazonaws.com/us-east-1_test",
           PRIVACY_BUCKET="privacy-clips-test")
A = "account-0001"
T = "tenant-0001"
HOUSE = "greenhouse-test"
SUB = "user-123456"
BUCKET = ENV["PRIVACY_BUCKET"]
NOW = int(time.time())


def error(code):
    return ClientError({"Error": {"Code": code}}, "synthetic")


class Pool:
    def __init__(self):
        self.people = {SUB: True, "other-1234": True}
        self.signed_out = set()

    def admin_get_user(self, Username, **kwargs):
        if Username not in self.people:
            raise error("UserNotFoundException")
        return {"Enabled": self.people[Username], "UserAttributes": [
            {"Name": "sub", "Value": Username}, {"Name": "email", "Value": "fixture@example.invalid"}]}

    def admin_user_global_sign_out(self, Username, **kwargs):
        self.signed_out.add(Username)

    def admin_disable_user(self, Username, **kwargs):
        self.people[Username] = False

    def admin_delete_user(self, Username, **kwargs):
        del self.people[Username]


class PrivacyTests(unittest.TestCase):
    def setUp(self):
        self.enterContext(patch.dict(os.environ, ENV))
        self.enterContext(mock_aws())
        self.enterContext(patch('privacy_api.time', SimpleNamespace(time=lambda: NOW)))
        db = boto3.resource("dynamodb", region_name="us-east-1")

        def make(name):
            return db.create_table(
                    TableName=name, BillingMode="PAY_PER_REQUEST",
                    AttributeDefinitions=[{"AttributeName": k, "AttributeType": "S"} for k in ("pk", "sk")],
                    KeySchema=[{"AttributeName": "pk", "KeyType": "HASH"}, {"AttributeName": "sk", "KeyType": "RANGE"}])

        self.db, self.ledger = make(ENV["TABLE_NAME"]), make(ENV["PRIVACY_TABLE"])
        self.enterContext(patch.object(app, "table", self.db))
        self.pool = Pool()
        self.enterContext(patch("privacy_api.boto3.client", side_effect=self.client))
        self.s3 = boto3.session.Session().client("s3", region_name="us-east-1")
        self.s3.create_bucket(Bucket=BUCKET)
        self.s3.put_bucket_versioning(Bucket=BUCKET, VersioningConfiguration={"Status": "Enabled"})
        self.video = Mock()
        self.video.describe_signaling_channel.side_effect = error("ResourceNotFoundException")
        for row in (*account_bootstrap_records(SUB, A, T, NOW),
                    *account_bootstrap_records("other-1234", "account-0002", "tenant-0002", NOW)):
            self.db.put_item(Item=row)
        self.own = {"tenantId": T, "accountId": A}
        self.put("GREENHOUSE#" + HOUSE, "METADATA", **self.own, name="A-Frame")
        self.put("ACCOUNT#" + A, "DEVICE#sensor-host", **self.own, greenhouseId=HOUSE)
        self.clips = [HOUSE + "/" + str(NOW-i) + "-" + c*32 + ".mp4" for i,c in enumerate("ab")]
        for clip in self.clips:
            self.s3.put_object(Bucket=BUCKET, Key="movies/" + T + "/" + clip, Body=b"one")
            self.s3.put_object(Bucket=BUCKET, Key="movies/" + T + "/" + clip, Body=b"two")
        self.other_key = "movies/tenant-0002/" + self.clips[0]
        self.s3.put_object(Bucket=BUCKET, Key=self.other_key, Body=b"independent")

    def client(self, name):
        return {"cognito-idp": self.pool, "s3": self.s3, "kinesisvideo": self.video}[name]

    def put(self, pk, sk, **fields):
        self.db.put_item(Item={"pk": pk, "sk": sk, **fields})

    def request(self, operation, body=None, sub=SUB, web=True, override=None, receipt=None):
        route = "POST /privacy-status" if operation == "status" else "POST /privacy/{action}"
        claims = dict(sub=sub, token_use="access", client_id="privacy-web" if web else "android", jti="sample",
            iss=ENV["POOL_ISSUER"], exp=NOW+600, auth_time=NOW,
            scope="openid" if web else "aws.cognito.signin.user.admin")
        claims.update(override or {})
        return {"requestContext": {"routeKey": route, "http": {"method": "POST"},
            "authorizer": {"jwt": {"claims": claims}}}, "headers": {"content-type": "application/json",
            "authorization": "Bearer " + (receipt or "sample")}, "pathParameters": {"action": operation},
            "body": json.dumps(body or {})}

    def call(self, operation, body=None, expected=200, **params):
        result = handler(self.request(operation, body, **params), None)
        self.assertEqual(result["statusCode"], expected, result["body"])
        self.assertEqual(result["headers"]["cache-control"], "private, no-store")
        return json.loads(result["body"])

    def review(self, action="account", selected=None, **params):
        result = self.call("review", {"action": action, "selected": selected or []}, **params)
        return dict(action=action, selected=selected or [], receipt=result["receipt"], confirm="DELETE")

    def work(self, receipt, elapsed=300):
        for _ in range(35):
            job = read(self.ledger, "QUEUE", digest(receipt))
            if not job or job["due"] > NOW + elapsed:
                return
            if advance(self.db, self.ledger, job, NOW + elapsed, self.pool, self.s3, self.video, BUCKET):
                return
        self.fail("No convergence")

    def test_both_pages_public_no_get_writes(self):
        for action in ("account", "data"):
            page = handler({"requestContext": {"routeKey": "GET /delete-"+action}}, None)
            self.assertEqual(page["statusCode"], 200)
            self.assertIn("text/html", page["headers"]["content-type"])
            for label in ("Greenhouse Studio", "Junecity LLC", "https://fixture.invalid/dev/delete-", "Sign in to review", "mailto:andre@junecity.studio"):
                self.assertIn(label, page["body"])
            self.assertNotIn("//junecity.studio", page["body"])
        self.assertEqual(0, self.ledger.scan()["Count"])

    def test_cancel_freshness_authorizer_and_bindings(self):
        for bad in ({"auth_time": NOW-310}, {"exp": NOW}, {"client_id":"wrong"}, {"iss":"bad"},
                    {"token_use":"id"}, {"scope":"invalid"}, {"sub":""}):
            self.call("review", {"action":"account", "selected":[]}, expected=401, override=bad)
        self.call("review", {"action":"account","selected":[], "accountId":"x"}, expected=400)
        request = self.review()
        for changed in [dict(action="data"), dict(selected=self.clips), dict(confirm="")]:
            self.call("confirm", {**request, **changed}, expected=409)
        self.call("confirm", request, expected=409, sub="other-1234")
        self.call("confirm", request, expected=409, override={"jti":"other"})
        self.call("status", receipt=request["receipt"], expected=404)
        with patch("privacy_api.time.time", return_value=NOW+CONFIRM_WINDOW+1):
            self.call("confirm", request, expected=409, override={"auth_time": NOW+300})
        self.assertFalse(self.ledger.query(KeyConditionExpression="pk=:q",
            ExpressionAttributeValues={":q":"QUEUE"})["Count"])
        self.assertTrue(self.pool.people[SUB])

    def test_two_cloud_clients_remove_only_chosen_versions(self):
        for web, clip in zip((True, False), self.clips):
            result = self.call("list", {"action":"data"}, web=web)
            self.assertIn(clip, [c["id"] for c in result["clips"]])
            request = self.review("data", [clip], web=web)
            self.call("confirm", request, expected=202, web=web)
            self.call("confirm", request, expected=202, web=web)
            receipt = request["receipt"]
            self.work(receipt, 0)
            self.assertEqual("processing", self.call("status", receipt=receipt)["statusText"])
            key = "movies/" + T + "/" + clip
            self.s3.put_object(Bucket=BUCKET, Key=key, Body=b"delayed")
            self.work(receipt)
            self.assertEqual("complete", self.call("status", receipt=receipt)["statusText"])
            self.assertFalse(self.s3.list_object_versions(Bucket=BUCKET, Prefix=key).get("Versions"))
            self.assertTrue(self.pool.people[SUB])
            if web:
                item = self.s3.get_object(Bucket=BUCKET, Key="movies/"+T+"/"+self.clips[1])
                self.assertEqual(b"two", item["Body"].read())
        self.assertTrue(read(self.db, "ACCOUNT#"+A, "ENTITLEMENT"))
        self.assertEqual(b"independent", self.s3.get_object(Bucket=BUCKET, Key=self.other_key)["Body"].read())

    def test_selection_rechecked_and_no_empty_or_cross_account(self):
        for selected, code in (([],400), (["../item"],409), (self.clips[:1]*2,400)):
            self.call("review", {"action":"data", "selected":selected}, expected=code)
        self.call("review", {"action":"data","selected":self.clips[:1]}, sub="other-1234", expected=409)
        request = self.review("data", self.clips[:1])
        self.put("GREENHOUSE#"+HOUSE, "METADATA", accountId="account-0002",tenantId="tenant-0002")
        self.call("confirm", request, expected=409)
        self.assertTrue(self.s3.head_object(Bucket=BUCKET, Key="movies/"+T+"/"+self.clips[0]))

    def test_full_account_retry_stale_phone_reenrollment_and_shared_boundary(self):
        device = dict(self.own, deviceId="sensor-host", enabled=True, deviceSecretHash=digest("q"*40), greenhouseId=HOUSE)
        self.put("DEVICE#sensor-host", "METADATA", **device)
        self.put("GREENHOUSE#"+HOUSE, "SNAPSHOT", **self.own)
        self.put("DEVICE#sensor-host", "STREAM_SESSION#test", tenantId=T)
        self.put("TEMPERATURE#"+enrollment_key(device,"sensor-host"), "probe", direction="LOW")
        self.put("RECOVERY#"+A, "RECOVERY_SETUP#home", **self.own)
        self.put("WIFI_SENSOR#aa", "METADATA", **self.own, sensorId="aa")
        self.put("WIFI_HOUSE#"+A+"#example","READING#01", sensorId="aa")
        self.put("WIFI_CONNECTION#connection","METADATA", sensorId="aa")
        self.put("CAMERA_BINDING#binding","OWNER",**self.own)
        self.put("PAIRING#challenge","CHALLENGE", **self.own)
        self.put("ACCOUNT#"+A,"CAMERA_STORAGE",purchaseToken="old")
        self.put("ACCOUNT#"+A,"ALERT#one",**self.own)
        self.put("DEVICE#untouched","METADATA",accountId="account-0002",tenantId="tenant-0002",greenhouseId=HOUSE)
        self.put("GREENHOUSE#independent","METADATA",accountId="account-0002",tenantId="tenant-0002")
        request = self.review()
        self.call("confirm",request,expected=202)
        receipt = request["receipt"]
        stale = event("/v1/device/devices/sensor-host/heartbeat", device_id="sensor-host")
        stale["headers"]["x-greenhouse-device-secret"] = "q"*40
        for e in (event("/v1/bootstrap",subject=SUB), stale):
            self.assertEqual(403, app.handler(e,None)["statusCode"])
        self.work(receipt, 0)
        self.assertIn(SUB,self.pool.signed_out)
        with patch.object(self.s3,"delete_objects", return_value={"Errors":[{"Code":"AccessDenied"}]}):
            self.assertRaises(RuntimeError,self.work,receipt)
        self.assertEqual("processing",self.call("status", receipt=receipt)["statusText"])
        self.work(receipt)
        self.assertEqual("complete",self.call("status", receipt=receipt)["statusText"])
        self.assertTrue(self.pool.people["other-1234"])
        self.assertNotIn(SUB,self.pool.people)
        self.assertTrue(read(self.db,"DEVICE#untouched","METADATA"))
        self.assertTrue(read(self.db,"GREENHOUSE#independent","METADATA"))
        for row in self.db.scan()["Items"]:
            self.assertFalse(belongs({"sub":SUB,"account":A,"tenant":T,"devices":{"sensor-host":True},
                                       "houses":{HOUSE:True},"wifi":{"aa":True}},row))
            self.assertNotIn(A, str(row))
            self.assertNotIn(T, str(row))
        self.assertEqual(1, self.s3.list_objects_v2(Bucket=BUCKET)["KeyCount"])
        self.assertEqual(403, app.handler(stale,None)["statusCode"])
        self.assertEqual(403, app.handler(event("/v1/bootstrap",subject=SUB),None)["statusCode"])
        new = event("/v1/bootstrap",subject="new-subject")
        new["requestContext"]["authorizer"]["jwt"]["claims"]["email"] = "fixture@example.invalid"
        result = app.handler(new,None)
        self.assertEqual(result["statusCode"],201)
        self.assertNotEqual(json.loads(result["body"])["tenantId"],T)

    def test_no_device_or_bootstrap_required(self):
        self.db.delete_item(Key={"pk":"USER#"+SUB,"sk":"ACCOUNT"})
        self.db.delete_item(Key={"pk":"ACCOUNT#"+A,"sk":"METADATA"})
        self.db.delete_item(Key={"pk":"ACCOUNT#"+A,"sk":"ENTITLEMENT"})
        request = self.review()
        self.call("confirm",request,expected=202)
        self.work(request["receipt"])
        self.assertNotIn(SUB,self.pool.people)

    def test_inconsistent_subject_is_denied(self):
        self.put("ACCOUNT#"+A,"METADATA", **self.own, cognitoSubject="other-1234")
        self.call("review", {"action":"account","selected":[]}, expected=403)


    def test_restore_gate_blocks_both_old_recovery_points_and_inflight_jobs(self):
        import runpy
        from pathlib import Path
        check = runpy.run_path(str(Path(__file__).resolve().parents[2] / "scripts/check-privacy-restore.py"))["check"]
        for request in (self.review("data", self.clips[:1]), self.review()):
            self.call("confirm", request, expected=202)
            with self.assertRaises(RuntimeError):
                check(self.ledger, NOW-60, NOW+600)
            self.work(request["receipt"])
            with self.assertRaises(RuntimeError):
                check(self.ledger, NOW-60, NOW+600)
            check(self.ledger, NOW+400, NOW+600)

    def test_ambiguous_membership_stops_before_media(self):
        self.put("USER#independent", "ACCOUNT", **self.own)
        request = self.review()
        self.call("confirm", request, expected=202)
        with self.assertRaises(RuntimeError):
            self.work(request["receipt"])
        self.assertTrue(read(self.db, "USER#independent", "ACCOUNT"))
        self.assertEqual(3, self.s3.list_objects_v2(Bucket=BUCKET)["KeyCount"])
        self.assertEqual("processing", self.call("status", receipt=request["receipt"])["statusText"])
