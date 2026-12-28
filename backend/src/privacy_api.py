"""Private deletion operations. Only trusted HTTP API v2 JWT authorizers supply claims."""
import base64
import hashlib
import hmac
import json
import os
import re
import secrets
import time
from pathlib import Path

import boto3
from boto3.dynamodb.conditions import Key
from botocore.exceptions import ClientError

from camera_archive import CLIP_NAME, recording_request
from domain import require_resource_id, AccessDenied

PLAY = "https://play.google.com/store/account/subscriptions"
RECEIPT_TTL = 30 * 86400
CONFIRM_WINDOW = 300
KEY_FORMAT = re.compile(r"[A-Za-z0-9_-]{43}")
HEADERS = {"cache-control": "private, no-store", "referrer-policy": "no-referrer",
           "x-content-type-options": "nosniff", "x-frame-options": "DENY",
           "permissions-policy": "camera=(), microphone=(), geolocation=()"}


class Invalid(Exception):
    def __init__(self, reason="invalid_request", code=400):
        self.reason, self.code = reason, code


def digest(value):
    return hashlib.sha256(value.encode()).hexdigest()


def response(code=200, **body):
    return {"statusCode": code, "headers": {**HEADERS, "content-type": "application/json"},
            "body": json.dumps(body)}


def page(action):
    nonce = secrets.token_urlsafe(24)
    auth = os.environ["LOGIN_ORIGIN"]
    csp = (f"default-src 'none'; script-src 'nonce-{nonce}'; style-src 'nonce-{nonce}'; "
           f"connect-src 'self' {auth}; frame-ancestors 'none'; base-uri 'none'; form-action 'self'")
    config = {"base": os.environ["PRIVACY_BASE"], "login": auth, "client": os.environ["WEB_CLIENT"],
              "action": action, "support": os.environ["PRIVACY_SUPPORT"], "play": PLAY}
    root = Path(__file__).parent
    content = (root / "privacy.html").read_text()
    for name, value in {"NONCE": nonce, "CONFIG": json.dumps(config).replace("<", "\\u003c"),
                        "JS": (root / "privacy.js").read_text(), "SUPPORT": config["support"],
                        "TITLE": "Delete account" if action == "account" else "Delete selected data",
                        "PLAY": PLAY, "BASE": config["base"], "MODE": action}.items():
        content = content.replace("{{" + name + "}}", value)
    return {"statusCode": 200, "headers": {**HEADERS, "content-security-policy": csp,
            "content-type": "text/html; charset=utf-8"}, "body": content}


def read(table, pk, sk):
    return table.get_item(Key={"pk": pk, "sk": sk}, ConsistentRead=True).get("Item") or {}


def owner(table, sub):
    """One Cognito subject per account in domain.account_bootstrap_records.
    Viewer/server pairings are devices, never additional owners."""
    mapping = read(table, "USER#" + sub, "ACCOUNT")
    if not mapping:
        # A confirmed user who has never finished bootstrap.
        return {"sub": sub, "account": "", "tenant": ""}
    if mapping.get("deletionId"):
        raise Invalid("deletion_in_progress", 409)
    account = require_resource_id(mapping.get("accountId"))
    tenant = require_resource_id(mapping.get("tenantId"))
    meta = read(table, "ACCOUNT#" + account, "METADATA")
    if (meta.get("accountId"), meta.get("tenantId"), meta.get("cognitoSubject")) != (account, tenant, sub):
        raise Invalid("ownership_unverified", 403)
    if meta.get("deletionId"):
        raise Invalid("deletion_in_progress", 409)
    return {"sub": sub, "account": account, "tenant": tenant}


def identity(event, pool, now):
    # API Gateway validates the signature with the configured regional pool JWKS.
    ctx = event["requestContext"]
    claims = ctx.get("authorizer", {}).get("jwt", {}).get("claims", {})
    sub = claims.get("sub", "")
    web = claims.get("client_id") == os.environ["WEB_CLIENT"]
    client = os.environ["WEB_CLIENT" if web else "ANDROID_CLIENT"]
    scope = "openid" if web else "aws.cognito.signin.user.admin"
    if (not sub or claims.get("iss") != os.environ["POOL_ISSUER"] or
            claims.get("token_use") != "access" or claims.get("client_id") != client or
            scope not in claims.get("scope", "").split() or
            not claims.get("jti") or int(claims.get("exp", 0)) <= now):
        raise Invalid("sign_in_required", 401)
    if not 0 <= now - int(claims.get("auth_time", 0)) <= CONFIRM_WINDOW:
        raise Invalid("sign_in_again", 401)
    info = pool.admin_get_user(UserPoolId=os.environ["POOL_ID"], Username=sub)
    attrs = {a["Name"]: a["Value"] for a in info["UserAttributes"]}
    if not info["Enabled"] or attrs.get("sub") != sub:
        raise Invalid("sign_in_required", 401)
    return sub, digest(client + ":" + claims["jti"]), attrs.get("email", "")


def houses(table, who):
    """Only an account's own server greenhouses can store archive clips."""
    ids = set()
    if not who["account"]:
        return ids
    pk = "ACCOUNT#" + who["account"]
    query = dict(KeyConditionExpression=Key("pk").eq(pk) & Key("sk").begins_with("DEVICE#"),
                 ConsistentRead=True)
    while True:
        page = table.query(**query)
        for device in page["Items"]:
            if (device.get("accountId"), device.get("tenantId")) == (who["account"], who["tenant"]) and device.get("greenhouseId"):
                ids.add(require_resource_id(device["greenhouseId"]))
        if not page.get("LastEvaluatedKey"):
            break
        query["ExclusiveStartKey"] = page["LastEvaluatedKey"]
    plan = read(table, pk, "GREENHOUSE_PLAN")
    if plan and plan.get("tenantId") != who["tenant"]:
        raise Invalid("ownership_unverified", 403)
    for house in plan.get("houses", []):
        if house.get("serverGreenhouseId"):
            ids.add(require_resource_id(house["serverGreenhouseId"]))
    return ids


def owned_house(table, who, house):
    row = read(table, "GREENHOUSE#" + require_resource_id(house), "METADATA")
    if (row.get("accountId"), row.get("tenantId")) != (who["account"], who["tenant"]):
        raise Invalid("selection_changed", 409)
    return row


def recordings(table, who, bucket, s3):
    if not bucket or not who["account"]:
        return []
    result = []
    for house in sorted(houses(table, who)):
        try:
            metadata = owned_house(table, who, house)
        except Invalid:
            continue
        prefix = f"movies/{who['tenant']}/{house}/"
        for page in s3.get_paginator("list_objects_v2").paginate(Bucket=bucket, Prefix=prefix):
            for obj in page.get("Contents", []):
                clip = obj["Key"][len(prefix):]
                match = CLIP_NAME.fullmatch(clip)
                if not match:
                    continue
                key = recording_request("ACCOUNT#" + who["account"], house, match[2])
                if read(table, **key).get("deleted"):
                    continue
                result.append({"id": house + "/" + clip, "house": metadata.get("name") or house,
                               "time": int(match[1])})
    return sorted(result, key=lambda entry: entry["time"], reverse=True)


def review_selection(table, who, selected, bucket, s3):
    if not isinstance(selected, list) or not 1 <= len(selected) <= 25 or not all(
            isinstance(item, str) and len(item) <= 150 for item in selected) or len(set(selected)) != len(selected):
        raise Invalid("select_recordings")
    if not bucket or not who["account"]:
        raise Invalid("selection_changed", 409)
    owned = set()
    for entry in selected:
        house, _, clip = entry.partition("/")
        if not CLIP_NAME.fullmatch(clip):
            raise Invalid("selection_changed", 409)
        owned_house(table, who, house)
        key = f"movies/{who['tenant']}/{entry}"
        try:
            s3.head_object(Bucket=bucket, Key=key)
        except ClientError as error:
            if error.response["Error"]["Code"] in {"404", "NoSuchKey", "NotFound"}:
                raise Invalid("selection_changed", 409) from None
            raise
        owned.add(house)
    return owned


def check_key(table, key, condition, values=None):
    return {"ConditionCheck": {"TableName": table.name, "Key": key,
                               "ConditionExpression": condition,
                               **({"ExpressionAttributeValues": values} if values else {})}}


def accept(table, ledger, who, session, body, now, bucket, s3):
    receipt = body.get("receipt")
    if not isinstance(receipt, str) or not KEY_FORMAT.fullmatch(receipt):
        raise Invalid()
    code = digest(receipt)
    pending = read(ledger, "RECEIPT", code)
    if (not pending or pending["expiresAt"] <= now or pending.get("session") != session or
            pending.get("subjectHash") != digest(who["sub"]) or body.get("action") != pending.get("action") or
            body.get("selected") != pending.get("selected") or body.get("confirm") != "DELETE"):
        raise Invalid("review_again", 409)
    if pending["status"] != "review":
        return response(202, status=pending["status"])
    if pending["owner"] != who:
        raise Invalid("review_again", 409)
    account = who["account"]
    whole = body["action"] == "account"
    selected = body["selected"]
    owned = set() if whole else review_selection(table, who, selected, bucket, s3)
    lock = {"pk": "LOCK", "sk": digest(who["sub"])}
    job = {"pk": "QUEUE", "sk": code, **who, "action": body["action"], "selected": selected,
           "revision": 0, "created": now, "due": now, "phase": "revoke" if whole else "clips"}
    transaction = [
        {"Put": {"TableName": ledger.name, "Item": job, "ConditionExpression": "attribute_not_exists(pk)"}},
        {"Put": {"TableName": ledger.name, "Item": {**lock, "job": code},
                 "ConditionExpression": "attribute_not_exists(pk)"}},
        {"Update": {"TableName": ledger.name, "Key": {"pk": "RECEIPT", "sk": code},
                    "UpdateExpression": "SET #s=:queued,expiresAt=:ttl REMOVE #owner",
                    "ConditionExpression": "#s=:review AND expiresAt>:now AND #owner=:who AND #session=:session",
                    "ExpressionAttributeNames": {"#s": "status", "#owner": "owner", "#session": "session"},
                    "ExpressionAttributeValues": {":queued": "processing", ":review": "review", ":now": now,
                        ":ttl": now + RECEIPT_TTL, ":who": who, ":session": session}}},
    ]
    user = {"pk": "USER#" + who["sub"], "sk": "ACCOUNT"}
    if account:
        metadata = {"pk": "ACCOUNT#" + account, "sk": "METADATA"}
        condition = "accountId=:a AND tenantId=:t AND cognitoSubject=:u AND attribute_not_exists(deletionId)"
        values = {":a": account, ":t": who["tenant"], ":u": who["sub"]}
        if whole:
            transaction.append({"Update": {"TableName": table.name, "Key": metadata,
                "UpdateExpression": "SET #s=:blocked, deletionId=:id",
                "ExpressionAttributeNames": {"#s": "state"}, "ConditionExpression": condition,
                "ExpressionAttributeValues": {**values, ":blocked": "DELETING", ":id": code}}})
        else:
            transaction.append(check_key(table, metadata, condition, values))
    linked = "accountId=:a AND tenantId=:t AND attribute_not_exists(deletionId)"
    link_values = {":a": account, ":t": who["tenant"]}
    if whole:
        transaction.append({"Put": {"TableName": table.name,
            "Item": {**user, "deletionId": code, **({"accountId": account, "tenantId": who["tenant"]} if account else {})},
            "ConditionExpression": linked if account else "attribute_not_exists(pk)",
            **({"ExpressionAttributeValues": link_values} if account else {})}})
    else:
        transaction.append(check_key(table, user, linked, link_values))
        for house in owned:
            transaction.append(check_key(table, {"pk": "GREENHOUSE#" + house, "sk": "METADATA"},
                "accountId=:a AND tenantId=:t", link_values))
        for entry in selected:
            house, clip = entry.split("/")
            match = CLIP_NAME.fullmatch(clip)
            key = recording_request(metadata["pk"], house, match[2])
            # Fence existing presigned PUTs, including legacy uploads with no receipt.
            transaction.append({"Put": {"TableName": table.name, "Item": {
                **key, "deleted": True, "createdAt": int(match[1]), "expiresAt": now + 7 * 86400},
                "ConditionExpression": "attribute_not_exists(pk) OR createdAt=:created",
                "ExpressionAttributeValues": {":created": int(match[1])}}})
            transaction.append({"Delete": {"TableName": table.name,
                "Key": {"pk": metadata["pk"], "sk": f"CAMERA_COMMAND#{house}#{match[2]}"}}})
    ledger.meta.client.transact_write_items(TransactItems=transaction)
    return response(202, status="processing")


def handle(event, table, ledger, pool, s3):
    ctx = event["requestContext"]
    route = ctx.get("routeKey", "")
    if not os.environ.get("PRIVACY_SUPPORT") and route != "POST /privacy-status":
        return response(503, error="privacy_not_configured")
    if route in ("GET /delete-account", "GET /delete-data"):
        return page(route.split("-")[-1])
    if ctx["http"]["method"] != "POST":
        raise Invalid("method", 405)
    now = int(time.time())
    headers = {k.lower(): v for k, v in event.get("headers", {}).items()}
    if route == "POST /privacy-status":
        # Read-only opaque capability. Never accept account, subject or email lookups.
        key = headers.get("authorization", "").removeprefix("Bearer ")
        if not KEY_FORMAT.fullmatch(key):
            raise Invalid("invalid_receipt", 404)
        row = read(ledger, "RECEIPT", digest(key))
        if not row or row["expiresAt"] <= now or row["status"] == "review":
            raise Invalid("invalid_receipt", 404)
        return response(statusText=row["status"])
    if route != "POST /privacy/{action}" or headers.get("content-type", "").split(";")[0] != "application/json":
        raise Invalid("invalid_request")
    sub, session, email = identity(event, pool, now)
    raw = event.get("body") or "{}"
    if len(raw) > 8192 or event.get("isBase64Encoded"):
        raise Invalid()
    body = json.loads(raw)
    if not isinstance(body, dict):
        raise Invalid()
    operation = event["pathParameters"]["action"]
    action = body.get("action")
    if action not in ("account", "data"):
        raise Invalid()
    expected = {"action", "selected"} if operation == "review" else {"action"}
    if operation == "confirm":
        expected |= {"confirm", "selected", "receipt"}
    if set(body) != expected:
        raise Invalid()
    who = owner(table, sub)
    bucket = os.environ.get("PRIVACY_BUCKET")
    if operation == "list" and action == "data":
        return response(clips=recordings(table, who, bucket, s3), email=email)
    if operation == "confirm":
        return accept(table, ledger, who, session, body, now, bucket, s3)
    if operation != "review":
        raise Invalid()
    selected = body["selected"]
    if action == "data":
        review_selection(table, who, selected, bucket, s3)
    elif selected != []:
        raise Invalid()
    receipt = secrets.token_urlsafe(32)
    ledger.put_item(Item={"pk": "RECEIPT", "sk": digest(receipt), "owner": who, "subjectHash": digest(sub),
                          "session": session, "status": "review", "action": action, "selected": selected,
                          "expiresAt": now + CONFIRM_WINDOW}, ConditionExpression="attribute_not_exists(pk)")
    return response(receipt=receipt, action=action, selected=selected, email=email, status="review")


def handler(event, context):
    try:
        dynamo = boto3.resource("dynamodb")
        return handle(event, dynamo.Table(os.environ["TABLE_NAME"]), dynamo.Table(os.environ["PRIVACY_TABLE"]),
                      boto3.client("cognito-idp"), boto3.client("s3"))
    except Invalid as exc:
        return response(exc.code, error=exc.reason)
    except (AccessDenied, ValueError, TypeError, KeyError, AttributeError, OverflowError):
        return response(400, error="invalid_request")
    except ClientError as exc:
        code = exc.response["Error"]["Code"]
        if code in ("NotAuthorizedException", "UserNotFoundException"):
            return response(401, error="sign_in_again")
        if code in ("TransactionCanceledException", "ConditionalCheckFailedException"):
            return response(409, error="review_again")
        return response(503, error="retry")
    except Exception:
        return response(503, error="retry")
