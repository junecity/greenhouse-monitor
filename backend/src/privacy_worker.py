"""Scheduled privacy sweeper. Strongly consistent reads, checkpointed pages, no customer payload in logs."""
import os
import time

import boto3
from boto3.dynamodb.conditions import Key
from botocore.exceptions import ClientError

from domain import require_resource_id, signaling_channel_name
from privacy_api import digest, read, owned_house, RECEIPT_TTL
from sensor_temperature import enrollment_key

# Longer than the 28s API timeout plus the 120s PUT / 180s GET URL lifetimes.
DRAIN_SECONDS = 240
PAGE_SIZE = 100


def item_key(row):
    return {"pk": row["pk"], "sk": row["sk"]}


def verify_identity(pool, sub, operation):
    # The pool uses email as a sign-in attribute. Never pass an alias to a destructive call.
    lookup = dict(UserPoolId=os.environ["POOL_ID"], Username=sub)
    try:
        person = pool.admin_get_user(**lookup)
        if next(a["Value"] for a in person["UserAttributes"] if a["Name"] == "sub") != sub:
            raise RuntimeError("identity_conflict")
        if person.get("Enabled", True) or operation == pool.admin_delete_user:
            operation(**lookup)
    except ClientError as exc:
        if exc.response["Error"]["Code"] != "UserNotFoundException":
            raise


def erase_versions(s3, bucket, prefix, *, exact=False):
    """Restart from the first remaining version on retry, including null versions/markers."""
    if not bucket:
        return
    for _ in range(20):
        objects = []
        for page in s3.get_paginator("list_object_versions").paginate(Bucket=bucket, Prefix=prefix):
            objects = [{"Key": item["Key"], "VersionId": item["VersionId"]}
                       for group in ("Versions", "DeleteMarkers") for item in page.get(group, [])
                       if item["Key"] == prefix or not exact]
            if objects:
                break
        if not objects:
            return
        result = s3.delete_objects(Bucket=bucket, Delete={"Objects": objects, "Quiet": True})
        if result.get("Errors"):
            raise RuntimeError("version_delete_failed")
    # A large account can take more than one invocation.
    raise RuntimeError("more_versions")


def same_owner(row, job):
    return (row.get("accountId"), row.get("tenantId")) == (job["account"], job["tenant"])


def discover(job, row):
    pk, sk = row["pk"], row["sk"]
    if pk.startswith("USER#") and sk == "ACCOUNT" and row.get("accountId") == job["account"]:
        if pk != "USER#" + job["sub"]:
            raise RuntimeError("ambiguous_membership")
    if pk.startswith("ACCOUNT#") and sk == "METADATA" and row.get("tenantId") == job["tenant"] and not same_owner(row, job):
        raise RuntimeError("tenant_conflict")
    if not same_owner(row, job):
        return
    if pk.startswith("GREENHOUSE#") and sk == "METADATA":
        house = require_resource_id(pk.split("#", 1)[1])
        job.setdefault("houses", {})[house] = True
    elif pk.startswith("DEVICE#") and sk == "METADATA":
        device = pk.split("#", 1)[1]
        job.setdefault("devices", {})[device] = True
        if row.get("greenhouseId"):
            job.setdefault("generations", {})[enrollment_key(row, device)] = True
    elif pk.startswith("WIFI_SENSOR#"):
        job.setdefault("wifi", {})[pk.split("#", 1)[1]] = True


def belongs(job, row):
    """Treat account/tenant mismatches as a hard boundary even for a previously seen key."""
    pk, sk = row["pk"], row["sk"]
    account = job["account"]
    if not account or pk in ("ADMIN_AUDIT", "USER#" + job["sub"]):
        return False
    if row.get("tenantId", job["tenant"]) != job["tenant"] or row.get("accountId", account) != account:
        return False
    if pk == "ACCOUNT#" + account:
        return sk != "METADATA"
    if pk == "RECOVERY#" + account or pk.startswith("WIFI_HOUSE#" + account + "#"):
        return True
    kind, _, value = pk.partition("#")
    if kind == "GREENHOUSE" and value in job.get("houses", {}):
        return True
    if kind == "DEVICE" and value in job.get("devices", {}):
        return True
    if kind == "WIFI_CONNECTION":
        return row.get("sensorId") in job.get("wifi", {})
    if kind in {"TEMPERATURE", "HUMIDITY", "HUMIDITY_POLICY"}:
        return value in job.get("generations", {})
    return kind in {"PAIRING", "SERVER_PAIRING", "STREAM_SESSION", "WIFI_SENSOR", "CAMERA_BINDING",
                    "DEVICE", "GREENHOUSE"} and same_owner(row, job)


def purge_row(table, row):
    # A new enrollment must never be deleted on the strength of an earlier scan.
    values, names, conditions = {}, {}, []
    for field in ("accountId", "tenantId", "sensorId", "deviceSecretHash", "cognitoSubject"):
        names["#" + field] = field
        if field in row:
            values[":" + field] = row[field]
            conditions.append(f"#{field}=:{field}")
        else:
            conditions.append(f"attribute_not_exists(#{field})")
    table.delete_item(Key=item_key(row), ConditionExpression=" AND ".join(conditions),
                      ExpressionAttributeNames=names, **({"ExpressionAttributeValues": values} if values else {}))


def clear_channel(video, house):
    name = signaling_channel_name(os.environ["ENVIRONMENT_NAME"], house)
    try:
        info = video.describe_signaling_channel(ChannelName=name)["ChannelInfo"]
        video.delete_signaling_channel(ChannelARN=info["ChannelARN"])
    except ClientError as exc:
        if exc.response["Error"]["Code"] != "ResourceNotFoundException":
            raise


def page(table, job):
    params = {"ConsistentRead": True, "Limit": PAGE_SIZE}
    if job.get("cursor"):
        params["ExclusiveStartKey"] = job["cursor"]
    data = table.scan(**params)
    for row in data["Items"]:
        if job["phase"] == "inventory":
            discover(job, row)
        elif belongs(job, row):
            purge_row(table, row)
            job["changed"] = True
    if data.get("LastEvaluatedKey"):
        job["cursor"] = data["LastEvaluatedKey"]
    else:
        job.pop("cursor", None)
        if job["phase"] == "inventory":
            job["phase"] = "media"
        elif job.pop("changed", False):
            job["phase"] = "sweep"
        else:
            job["phase"] = "identity"


def checkpoint(ledger, job):
    revision = job.get("revision", 0)
    job["revision"] = revision + 1
    ledger.put_item(Item=job, ConditionExpression="attribute_exists(pk) AND (attribute_not_exists(revision) OR revision=:old)",
                    ExpressionAttributeValues={":old": revision})


def finish(table, ledger, job, now):
    code = job["sk"]
    tx = [{"Delete": {"TableName": ledger.name, "Key": item_key(job),
                      "ConditionExpression": "revision=:v", "ExpressionAttributeValues": {":v": job["revision"]}}},
          {"Delete": {"TableName": ledger.name, "Key": {"pk": "LOCK", "sk": digest(job["sub"])},
                      "ConditionExpression": "job=:j", "ExpressionAttributeValues": {":j": code}}},
          {"Put": {"TableName": ledger.name, "Item": {"pk": "RECEIPT", "sk": code, "status": "complete",
                "expiresAt": now + RECEIPT_TTL}}}]
    if job["action"] == "account":
        # A stale access token may still pass API Gateway after pool deletion. Keep a
        # short, non-login placeholder past all client token lifetimes; never revive a sub.
        tx.append({"Put": {"TableName": table.name,
            "Item": {"pk": "USER#" + job["sub"], "sk": "ACCOUNT", "deletionId": code, "expiresAt": now+3600},
            "ConditionExpression": "deletionId=:id", "ExpressionAttributeValues": {":id": code}}})
        if job["account"]:
            tx.append({"Delete": {"TableName": table.name,
                "Key": {"pk": "ACCOUNT#" + job["account"], "sk": "METADATA"},
                "ConditionExpression": "deletionId=:id AND cognitoSubject=:sub",
                "ExpressionAttributeValues": {":id": code, ":sub": job["sub"]}}})
    # A restore must be more recent than every completion (also selected clips).
    # Random receipt digests contain no account or recording identifiers.
    tx.append({"Put": {"TableName": ledger.name, "Item": {
        "pk": "RESTORE", "sk": code, "completedAt": now, "expiresAt": now + 37*86400}}})
    ledger.meta.client.transact_write_items(TransactItems=tx)


def advance(table, ledger, job, now, pool, s3, video, bucket):
    sub, account = job["sub"], job["account"]
    phase = job["phase"]
    if phase == "clips":
        for entry in job["selected"]:
            house, _ = entry.split("/")
            owned_house(table, job, house)
            erase_versions(s3, bucket, f"movies/{job['tenant']}/{entry}", exact=True)
        if now < job["created"] + DRAIN_SECONDS:
            job["due"] = job["created"] + DRAIN_SECONDS
        else:
            finish(table, ledger, job, now)
            return True
    else:
        link = read(table, "USER#" + sub, "ACCOUNT")
        meta = read(table, "ACCOUNT#" + account, "METADATA") if account else {}
        if link.get("deletionId") != job["sk"] or (account and (
                not same_owner(meta, job) or meta.get("cognitoSubject") != sub or
                meta.get("deletionId") != job["sk"] or meta.get("state") != "DELETING")):
            raise RuntimeError("invalid_fence")
        if phase == "revoke":
            verify_identity(pool, sub, pool.admin_user_global_sign_out)
            verify_identity(pool, sub, pool.admin_disable_user)
            job["due"] = job["created"] + DRAIN_SECONDS
            job["phase"] = "inventory" if account else "identity"
        elif phase in ("inventory", "sweep"):
            page(table, job)
        elif phase == "media":
            for house in job.get("houses", {}):
                owned_house(table, job, house)
                clear_channel(video, house)
            if bucket:
                erase_versions(s3, bucket, f"movies/{job['tenant']}/")
            job["phase"] = "sweep"
        elif phase == "identity":
            verify_identity(pool, sub, pool.admin_delete_user)
            try:
                pool.admin_get_user(UserPoolId=os.environ["POOL_ID"], Username=sub)
            except ClientError as error:
                if error.response["Error"]["Code"] != "UserNotFoundException":
                    raise
            else:
                raise RuntimeError("identity_remains")
            finish(table, ledger, job, now)
            return True
        else:
            raise RuntimeError("unknown_phase")
    checkpoint(ledger, job)
    return False


def handler(event, context):
    # A single reserved invocation advances bounded, durable checkpoints.
    db = boto3.resource("dynamodb")
    table, ledger = db.Table(os.environ["TABLE_NAME"]), db.Table(os.environ["PRIVACY_TABLE"])
    clients = (boto3.client("cognito-idp"), boto3.client("s3"), boto3.client("kinesisvideo"),
               os.environ.get("PRIVACY_BUCKET"))
    params = {"KeyConditionExpression": Key("pk").eq("QUEUE"), "ConsistentRead": True}
    while True:
        result = ledger.query(**params)
        for job in result["Items"]:
            if int(job["due"]) > time.time():
                continue
            try:
                for _ in range(25):
                    if context.get_remaining_time_in_millis() < 20000:
                        return
                    if advance(table, ledger, job, int(time.time()), *clients) or job["due"] > time.time():
                        break
            except Exception:
                # Do not emit SDK exceptions, credentials, object names or customer identifiers.
                job = read(ledger, "QUEUE", job["sk"])
                if job:
                    job["attempts"] = int(job.get("attempts", 0)) + 1
                    job["due"] = int(time.time()) + min(3600, 30 * 2 ** min(7, job["attempts"]))
                    checkpoint(ledger, job)
                    if job["attempts"] >= 3:
                        ledger.update_item(Key={"pk": "RECEIPT", "sk": job["sk"]},
                            UpdateExpression="SET #s=:state", ExpressionAttributeNames={"#s": "status"},
                            ExpressionAttributeValues={":state": "delayed"})
                print('{"event":"privacy_retry"}')
                raise RuntimeError("privacy_retry") from None
        if not result.get("LastEvaluatedKey"):
            return
        params["ExclusiveStartKey"] = result["LastEvaluatedKey"]
