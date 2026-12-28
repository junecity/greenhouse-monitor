from __future__ import annotations

import json
import gzip
import io
import hashlib
import hmac
import os
import re
import secrets
import time
import uuid
from datetime import datetime, timezone
from decimal import Decimal

import boto3
from boto3.dynamodb.conditions import Key
from botocore.exceptions import BotoCoreError, ClientError
from botocore.config import Config

from alert_rules import greenhouse_rules, heartbeat_rules, load_rules
import greenhouse_plan
import remote_recording
import sensor_offline
import wifi_sensors
from camera_archive import archive
from alerts import LEGACY_TEMPERATURE_MESSAGE, alert_record_key, new_alert, temperature_breach_message
from sensor_temperature import (
    HUMIDITY, TEMPERATURE, apply_observations, current_sensor_house, enrollment_key, humidity_policy_key,
    parse_observations, recent_recoveries,
    record_recovery, recovery_inbox_key, track_for_recovery,
)
from domain import AccessDenied, Principal, account_bootstrap_records, authorize_stream, pairing_code_hash, require_active_session_lease, require_device_id, require_resource_id
from kinesis_session import connection_config, ensure_channel
from google_play_verifier import GooglePlayVerificationError, verify_google_play_purchase
from play_notifications import handle as play_notification


table = boto3.resource("dynamodb").Table(os.environ["TABLE_NAME"])
PENDING_SESSION_SECONDS = 300
AUTHORIZATION_LEASE_SECONDS = 120
MAXIMUM_SESSION_SECONDS = 4 * 60 * 60
MAX_ALERT_QUERY_PAGES = 5
MAX_SNAPSHOT_BYTES = 350_000
SERVER_PAIRING_SECONDS = 120


def response(status: int, body: dict):
    return {"statusCode": status, "headers": {"content-type": "application/json", "cache-control": "no-store"}, "body": json.dumps(body, default=lambda value: int(value) if isinstance(value, Decimal) else str(value))}


def subject_from(event) -> str:
    claims = event.get("requestContext", {}).get("authorizer", {}).get("jwt", {}).get("claims", {})
    subject = claims.get("sub")
    if not subject:
        raise AccessDenied("unauthenticated")
    return subject


def principal_from(event) -> Principal:
    subject = subject_from(event)
    account = table.get_item(Key={"pk": f"USER#{subject}", "sk": "ACCOUNT"}, ConsistentRead=True).get("Item")
    if account and account.get("deletionId"):
        raise AccessDenied("account_deleted")
    if not account:
        raise AccessDenied("account_missing")
    account_metadata = table.get_item(
        Key={"pk": f"ACCOUNT#{account['accountId']}", "sk": "METADATA"}, ConsistentRead=True
    ).get("Item")
    if account_metadata and account_metadata.get("state", "ACTIVE") != "ACTIVE":
        raise AccessDenied("account_suspended")
    device_id = event.get("headers", {}).get("x-greenhouse-device-id", "")
    if not device_id:
        raise AccessDenied("device_missing")
    return Principal(account["accountId"], account["tenantId"], device_id)


def device_principal_from(event) -> Principal:
    headers = {str(key).lower(): str(value) for key, value in (event.get("headers") or {}).items()}
    device_id = require_device_id(headers.get("x-greenhouse-device-id", ""))
    device_secret = headers.get("x-greenhouse-device-secret", "")
    if len(device_secret) < 32 or len(device_secret) > 256:
        raise AccessDenied("device_credential_missing")
    device = table.get_item(Key={"pk": f"DEVICE#{device_id}", "sk": "METADATA"}, ConsistentRead=True).get("Item")
    supplied_hash = hashlib.sha256(device_secret.encode("utf-8")).hexdigest()
    if not device or not device.get("enabled") or not hmac.compare_digest(str(device.get("deviceSecretHash", "")), supplied_hash):
        raise AccessDenied("device_credential_invalid")
    account = table.get_item(Key={"pk": f"ACCOUNT#{device['accountId']}", "sk": "METADATA"}, ConsistentRead=True).get("Item")
    if account and account.get("deletionId"):
        raise AccessDenied("account_deleted")
    if not account or account.get("state", "ACTIVE") != "ACTIVE":
        raise AccessDenied("account_suspended")
    return Principal(device["accountId"], device["tenantId"], device_id)


def route_parts(event: dict) -> list[str]:
    """Return application route segments for both local and staged HTTP API events."""
    parts = [value for value in event.get("rawPath", "").split("/") if value]
    stage = str(event.get("requestContext", {}).get("stage") or "").strip("/")
    if stage and parts and parts[0] == stage:
        return parts[1:]
    return parts


def account_device_record(device: dict) -> dict:
    return {
        "pk": f"ACCOUNT#{device['accountId']}", "sk": f"DEVICE#{device['deviceId']}",
        "deviceId": device["deviceId"], "tenantId": device["tenantId"],
        "accountId": device["accountId"], "role": device["role"],
        "greenhouseId": device.get("greenhouseId"), "enabled": bool(device.get("enabled")),
        "communicationSuspended": bool(device.get("communicationSuspended")),
        "clientRole": device.get("clientRole"),
        "createdAt": int(device["createdAt"]),
        "adminEntity": "ACCOUNT_DEVICE",
        "adminSort": f"{int(device['createdAt']):020d}#{device['deviceId']}",
    }


def bootstrap_account(event):
    subject = subject_from(event)
    claims = event.get("requestContext", {}).get("authorizer", {}).get("jwt", {}).get("claims", {})
    existing = table.get_item(Key={"pk": f"USER#{subject}", "sk": "ACCOUNT"}, ConsistentRead=True).get("Item")
    if existing and existing.get("deletionId"):
        raise AccessDenied("account_deleted")
    if existing:
        metadata = table.get_item(
            Key={"pk": f"ACCOUNT#{existing['accountId']}", "sk": "METADATA"},
            ConsistentRead=True,
        ).get("Item") or {}
        linked_subject = str(metadata.get("cognitoSubject") or "")
        if linked_subject and linked_subject != subject:
            raise AccessDenied("account_identity_mismatch")
        created_at = int(existing.get("createdAt", int(datetime.now(timezone.utc).timestamp())))
        updates = ["cognitoSubject=:subject", "adminEntity=:entity", "adminSort=:sort"]
        values = {
            ":subject": subject, ":entity": "ACCOUNT",
            ":sort": f"{created_at:020d}#{existing['accountId']}",
        }
        if claims.get("email"):
            updates.append("email=:email")
            values[":email"] = str(claims["email"]).strip().lower()[:320]
        if claims.get("name"):
            updates.append("displayName=:name")
            values[":name"] = str(claims["name"]).strip()[:120]
        table.update_item(
            Key={"pk": f"ACCOUNT#{existing['accountId']}", "sk": "METADATA"},
            UpdateExpression=f"SET {', '.join(updates)}",
            ConditionExpression="tenantId=:tenant AND attribute_not_exists(deletionId)",
            ExpressionAttributeValues={**values, ":tenant": existing["tenantId"]},
        )
        return response(200, {"accountId": existing["accountId"], "tenantId": existing["tenantId"]})

    now = int(datetime.now(timezone.utc).timestamp())
    account_id = f"account-{uuid.uuid4().hex}"
    tenant_id = f"tenant-{uuid.uuid4().hex}"
    records = account_bootstrap_records(
        subject, account_id, tenant_id, now,
        email=claims.get("email"), display_name=claims.get("name"),
    )
    try:
        table.meta.client.transact_write_items(TransactItems=[
            {"Put": {
                "TableName": table.name,
                "Item": item,
                "ConditionExpression": "attribute_not_exists(pk)",
            }} for item in records
        ])
        return response(201, {"accountId": account_id, "tenantId": tenant_id})
    except ClientError as error:
        if error.response.get("Error", {}).get("Code") != "TransactionCanceledException":
            raise
        existing = table.get_item(Key={"pk": f"USER#{subject}", "sk": "ACCOUNT"}, ConsistentRead=True).get("Item")
        if not existing:
            raise
        if existing.get("deletionId"):
            raise AccessDenied("account_deleted")
        return response(200, {"accountId": existing["accountId"], "tenantId": existing["tenantId"]})


def register_server_device(event, principal: Principal):
    body = json.loads(event.get("body") or "{}")
    device_id = require_device_id(body.get("deviceId", ""))
    greenhouse_id = require_resource_id(body.get("greenhouseId", ""))
    if principal.device_id != device_id:
        raise AccessDenied("device_mismatch")
    if body.get("role") != "GREENHOUSE_SERVER":
        raise AccessDenied("invalid_device_role")
    now = int(datetime.now(timezone.utc).timestamp())
    device = {
        "pk": f"DEVICE#{device_id}", "sk": "METADATA", "deviceId": device_id,
        "tenantId": principal.tenant_id, "accountId": principal.account_id,
        "role": "GREENHOUSE_SERVER", "greenhouseId": greenhouse_id, "enabled": True, "communicationSuspended": False, "createdAt": now,
        "adminEntity": "DEVICE", "adminSort": f"{now:020d}#{device_id}",
    }
    greenhouse = {
        "pk": f"GREENHOUSE#{greenhouse_id}", "sk": "METADATA", "greenhouseId": greenhouse_id,
        "tenantId": principal.tenant_id, "accountId": principal.account_id,
        "serverDeviceId": device_id, "enabled": True, "createdAt": now,
        "adminEntity": "GREENHOUSE", "adminSort": f"{now:020d}#{greenhouse_id}",
    }
    slot = greenhouse_plan.server_allocation(table, principal, greenhouse_id, body.get("planHouseId"),
                                            body.get("greenhouseName") or "Greenhouse", play_catalog)
    table.meta.client.transact_write_items(TransactItems=[
        {"Put": {
            "TableName": table.name, "Item": device,
            "ConditionExpression": "attribute_not_exists(pk) OR (tenantId=:tenant AND accountId=:account AND #role=:role)",
            "ExpressionAttributeNames": {"#role": "role"},
            "ExpressionAttributeValues": {
                ":tenant": principal.tenant_id, ":account": principal.account_id,
                ":role": "GREENHOUSE_SERVER",
            },
        }},
        {"Put": {
            "TableName": table.name, "Item": greenhouse,
            "ConditionExpression": "attribute_not_exists(pk) OR (tenantId=:tenant AND accountId=:account AND serverDeviceId=:device)",
            "ExpressionAttributeValues": {
                ":tenant": principal.tenant_id, ":account": principal.account_id,
                ":device": device_id,
            },
        }},
        {"Put": {
            "TableName": table.name, "Item": account_device_record(device),
            "ConditionExpression": "attribute_not_exists(pk) OR (tenantId=:tenant AND accountId=:account)",
            "ExpressionAttributeValues": {":tenant": principal.tenant_id, ":account": principal.account_id},
        }},
        slot,
    ])
    return response(201, {
        "id": device_id, "greenhouseId": greenhouse_id,
        "tenantId": principal.tenant_id, "role": "GREENHOUSE_SERVER", "enabled": True,
    })


def register_client_device(event, principal: Principal):
    body = json.loads(event.get("body") or "{}")
    device_id = require_device_id(body.get("deviceId", ""))
    if principal.device_id != device_id:
        raise AccessDenied("device_mismatch")
    if body.get("role") != "VIEWER_CLIENT":
        raise AccessDenied("invalid_device_role")
    now = int(datetime.now(timezone.utc).timestamp())
    existing = table.get_item(Key={"pk": f"DEVICE#{device_id}", "sk": "METADATA"}, ConsistentRead=True).get("Item")
    if existing and not existing.get("enabled"):
        raise AccessDenied("device_disabled")
    created_at = int(existing.get("createdAt", now)) if existing else now
    account = table.get_item(Key={"pk": f"ACCOUNT#{principal.account_id}", "sk": "METADATA"}, ConsistentRead=True).get("Item", {})
    primary_device_id = account.get("primaryClientDeviceId")
    client_role = "PRIMARY_CLIENT" if not primary_device_id or primary_device_id == device_id else "ADDITIONAL_CLIENT"
    device = {
        "pk": f"DEVICE#{device_id}", "sk": "METADATA", "deviceId": device_id,
        "tenantId": principal.tenant_id, "accountId": principal.account_id,
        "role": "VIEWER_CLIENT", "clientRole": client_role, "enabled": True, "createdAt": created_at,
        "adminEntity": "DEVICE", "adminSort": f"{created_at:020d}#{device_id}",
    }
    table.meta.client.transact_write_items(TransactItems=[
        {"Put": {
            "TableName": table.name, "Item": device,
            "ConditionExpression": "attribute_not_exists(pk) OR (tenantId=:tenant AND accountId=:account AND #role=:role)",
            "ExpressionAttributeNames": {"#role": "role"},
            "ExpressionAttributeValues": {":tenant": principal.tenant_id, ":account": principal.account_id, ":role": "VIEWER_CLIENT"},
        }},
        {"Put": {
            "TableName": table.name, "Item": account_device_record(device),
            "ConditionExpression": "attribute_not_exists(pk) OR (tenantId=:tenant AND accountId=:account)",
            "ExpressionAttributeValues": {":tenant": principal.tenant_id, ":account": principal.account_id},
        }},
        {"Update": {
            "TableName": table.name,
            "Key": {"pk": f"ACCOUNT#{principal.account_id}", "sk": "METADATA"},
            "UpdateExpression": "SET primaryClientDeviceId=if_not_exists(primaryClientDeviceId,:device)",
            "ConditionExpression": "tenantId=:tenant AND accountId=:account",
            "ExpressionAttributeValues": {":device": device_id, ":tenant": principal.tenant_id, ":account": principal.account_id},
        }},
    ])
    return response(201 if not existing else 200, {
        "id": device_id, "tenantId": principal.tenant_id, "role": "VIEWER_CLIENT", "clientRole": client_role, "enabled": True,
    })


def get_owned(kind: str, object_id: str, tenant_id: str):
    item = table.get_item(Key={"pk": f"{kind}#{object_id}", "sk": "METADATA"}, ConsistentRead=True).get("Item")
    if not item or item.get("tenantId") != tenant_id:
        raise AccessDenied("not_found")
    return item


def create_pairing_challenge(principal: Principal, server_device_id: str):
    if principal.device_id != server_device_id:
        raise AccessDenied("device_mismatch")
    server = get_owned("DEVICE", server_device_id, principal.tenant_id)
    if server.get("role") != "GREENHOUSE_SERVER" or not server.get("enabled"):
        raise AccessDenied("server_device")
    code = secrets.token_urlsafe(24)
    code_hash = pairing_code_hash(code)
    now = int(datetime.now(timezone.utc).timestamp())
    expires_at = now + 300
    table.put_item(
        Item={
            "pk": f"PAIRING#{code_hash}", "sk": "CHALLENGE", "tenantId": principal.tenant_id,
            "accountId": principal.account_id, "serverDeviceId": server_device_id,
            "createdAt": now, "expiresAt": expires_at,
        },
        ConditionExpression="attribute_not_exists(pk)",
    )
    return response(201, {"challengeId": code_hash[:16], "displayCode": code, "serverDeviceId": server_device_id, "expiresAt": expires_at})


def claim_pairing_challenge(event, principal: Principal):
    body = json.loads(event.get("body") or "{}")
    viewer_device_id = require_device_id(body.get("viewerDeviceId", ""))
    if principal.device_id != viewer_device_id:
        raise AccessDenied("device_mismatch")
    code_hash = pairing_code_hash(body.get("pairingCode", ""))
    now = int(datetime.now(timezone.utc).timestamp())
    challenge = table.update_item(
        Key={"pk": f"PAIRING#{code_hash}", "sk": "CHALLENGE"},
        UpdateExpression="SET claimedAt=:now, claimedBy=:viewer",
        ConditionExpression="tenantId=:tenant AND accountId=:account AND expiresAt>:now AND attribute_not_exists(claimedAt)",
        ExpressionAttributeValues={
            ":now": now, ":viewer": viewer_device_id,
            ":tenant": principal.tenant_id, ":account": principal.account_id,
        },
        ReturnValues="ALL_NEW",
    ).get("Attributes", {})
    server = get_owned("DEVICE", challenge["serverDeviceId"], principal.tenant_id)
    device = {
        "pk": f"DEVICE#{viewer_device_id}", "sk": "METADATA", "deviceId": viewer_device_id,
        "tenantId": principal.tenant_id, "accountId": principal.account_id,
        "role": "VIEWER_CLIENT", "enabled": True,
        "pairedServerDeviceId": challenge["serverDeviceId"], "greenhouseId": server.get("greenhouseId"), "createdAt": now,
        "adminEntity": "DEVICE", "adminSort": f"{now:020d}#{viewer_device_id}",
    }
    table.meta.client.transact_write_items(TransactItems=[
        {"Put": {
            "TableName": table.name, "Item": device,
            "ConditionExpression": "attribute_not_exists(pk) OR (tenantId=:tenant AND accountId=:account AND #role=:viewerRole)",
            "ExpressionAttributeNames": {"#role": "role"},
            "ExpressionAttributeValues": {":tenant": principal.tenant_id, ":account": principal.account_id, ":viewerRole": "VIEWER_CLIENT"},
        }},
        {"Put": {
            "TableName": table.name, "Item": account_device_record(device),
            "ConditionExpression": "attribute_not_exists(pk) OR (tenantId=:tenant AND accountId=:account)",
            "ExpressionAttributeValues": {":tenant": principal.tenant_id, ":account": principal.account_id},
        }},
    ])
    return response(201, {"id": viewer_device_id, "tenantId": principal.tenant_id, "role": "VIEWER_CLIENT", "enabled": True, "greenhouseId": server.get("greenhouseId")})


def require_enabled_requester(principal: Principal) -> dict:
    requester = get_owned("DEVICE", principal.device_id, principal.tenant_id)
    if not requester.get("enabled") or requester.get("communicationSuspended") or requester.get("accountId") != principal.account_id:
        raise AccessDenied("device_disabled")
    return requester


def require_client_requester(principal: Principal) -> dict:
    requester = require_enabled_requester(principal)
    if requester.get("role") != "VIEWER_CLIENT":
        raise AccessDenied("client_device_required")
    return requester


def current_device(principal: Principal):
    device = get_owned("DEVICE", principal.device_id, principal.tenant_id)
    if not device.get("enabled") or device.get("accountId") != principal.account_id:
        raise AccessDenied("device_disabled")
    return response(200, {
        "id": device["deviceId"], "tenantId": device["tenantId"], "role": device["role"],
        "enabled": True, "greenhouseId": device.get("greenhouseId"),
        "communicationSuspended": bool(device.get("communicationSuspended")), "clientRole": device.get("clientRole"),
    })


def list_devices(principal: Principal):
    require_client_requester(principal)
    result = table.query(
        KeyConditionExpression=Key("pk").eq(f"ACCOUNT#{principal.account_id}") & Key("sk").begins_with("DEVICE#"),
        ConsistentRead=True,
    )
    now = int(datetime.now(timezone.utc).timestamp())
    devices = []
    for item in result.get("Items", []):
        if item.get("tenantId") != principal.tenant_id:
            continue
        primary = table.get_item(Key={"pk": f"DEVICE#{item['deviceId']}", "sk": "METADATA"}, ConsistentRead=True).get("Item", item)
        if primary.get("tenantId") != principal.tenant_id or primary.get("accountId") != principal.account_id:
            continue
        last_heartbeat = int(primary.get("lastHeartbeat", 0))
        target = pending_update(primary, now, primary.get("appVersionCode"))
        devices.append({
            "id": item["deviceId"], "tenantId": item["tenantId"], "role": item["role"],
            "enabled": bool(primary.get("enabled")), "communicationSuspended": bool(primary.get("communicationSuspended")),
            "clientRole": primary.get("clientRole"), "greenhouseId": item.get("greenhouseId"),
            "appVersion": primary.get("appVersion"), "appVersionCode": primary.get("appVersionCode"),
            "updateStatus": primary.get("updateStatus"),
            "managedUpdates": primary.get("managedUpdates") is True,
            "updateMode": update_mode(primary),
            "requestedUpdateCode": target,
            "requestedUpdateMode": requested_update_mode(primary) if target else None,
            "requestedUpdateId": primary.get("requestedUpdateId") if target else None,
            "createdAtEpochMs": int(item.get("createdAt", 0)) * 1000,
            "enrollmentEpochMs": max(int(primary.get("reauthorizedAt", 0)), int(item.get("createdAt", 0))) * 1000,
            "lastDataUploadEpochMs": int(primary.get("lastDataUpload", 0)) * 1000 or None,
            "sensorHumidityMode": primary.get("sensorHumidityMode") is True,
            "sensorTemperatureMode": primary.get("sensorTemperatureMode") is True,
            "lastSeenAtEpochMs": last_heartbeat * 1000 if last_heartbeat else None,
            "online": bool(primary.get("enabled")) and not primary.get("communicationSuspended") and last_heartbeat > 0 and now - last_heartbeat <= 180,
        })
    servers = [device for device in devices if device["role"] == "GREENHOUSE_SERVER"]
    if servers:
        release = inventory_server_release()
        for server in servers:
            server["latestReleaseCode"] = release["versionCode"] if release else None
            server["latestReleaseName"] = release["versionName"] if release else None
    return response(200, {"devices": sorted(devices, key=lambda value: value["createdAtEpochMs"])})


# Builds before 73 do not understand the heartbeat update notice.
FIRST_UPDATE_RECEIVER = 73
ORDINARY_INSTALL_MODES = ("CONFIRM_ON_SERVER", "SELF_UPDATE")
UPDATE_ORDER_FIELDS = ("requestedUpdateCode", "updateUntil", "updateRequiresManaged", "requestedUpdateMode", "requestedUpdateId")
_release_cache = None


def inventory_server_release():
    # The device screen polls every five seconds. Share a brief catalog cache within
    # each Lambda instance. Installation requests always recheck the release.
    global _release_cache
    catalog = (os.environ.get("SERVER_RELEASE_BUCKET"), os.environ.get("ENVIRONMENT_NAME"))
    now = time.monotonic()
    if _release_cache and _release_cache[0] == catalog and now < _release_cache[1]:
        return _release_cache[2]
    try:
        release = latest_server_release()
    except (BotoCoreError, ClientError):
        print(json.dumps({"event": "server_release_catalog_unavailable"}))
        release = None
    _release_cache = catalog, now + 30, release
    return release


def update_mode(device):
    if device.get("managedUpdates") is True:
        return "MANAGED"
    mode = device.get("updateMode")
    return mode if mode in ORDINARY_INSTALL_MODES else "MANUAL"


def requested_update_mode(device):
    # Legacy requests on an ordinary phone can only deliver a reminder.
    return device.get("requestedUpdateMode", "MANAGED" if device.get("managedUpdates") is True else "MANUAL")


def same_update_mode_condition(device, values):
    if "updateMode" not in device:
        return "attribute_not_exists(updateMode)"
    values[":previousMode"] = device["updateMode"]
    return "updateMode=:previousMode"


def pending_update(device, now, installed):
    target = int(device.get("requestedUpdateCode", 0))
    order = requested_update_mode(device)
    capability = update_mode(device)
    if (installed and FIRST_UPDATE_RECEIVER <= installed < target
            and device.get("enabled") and not device.get("communicationSuspended")
            and (order == capability or (order == "MANUAL" and capability in ORDINARY_INSTALL_MODES))
            and (order not in ORDINARY_INSTALL_MODES or device.get("requestedUpdateId"))
            and ("updateRequiresManaged" not in device or
                 device["updateRequiresManaged"] is (device.get("managedUpdates") is True))
            and device.get("updateUntil", 0) > now):
        return target
    return None


def latest_server_release():
    bucket = os.environ.get("SERVER_RELEASE_BUCKET")
    if not bucket:
        return None
    key = f"releases/{os.environ['ENVIRONMENT_NAME']}/android/latest.json"
    storage = boto3.client("s3", config=Config(signature_version="s3v4"))
    try:
        obj = storage.get_object(Bucket=bucket, Key=key)
    except ClientError as error:
        if error.response["Error"]["Code"] in {"403", "404", "AccessDenied", "NoSuchKey", "NotFound"}:
            return None
        raise
    stream = obj["Body"]
    try:
        data = stream.read(4097)
        if len(data) > 4096:
            return None
        manifest = json.loads(data)
    except (ValueError, UnicodeError):
        return None
    finally:
        stream.close()
    if not isinstance(manifest, dict):
        return None
    code, name = manifest.get("versionCode"), manifest.get("versionName")
    if type(code) is not int or not FIRST_UPDATE_RECEIVER < code <= 2_100_000_000:
        return None
    if not isinstance(name, str) or not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9.+_-]{0,39}", name):
        return None
    # A stale pointer must not advertise a withdrawn or incompletely published package.
    if not server_release(code, include_url=False):
        return None
    return {"versionCode": code, "versionName": name}


def server_release(target, *, include_url=True):
    # Only the release publisher can write into this bucket. Clients select a version, never a URL.
    bucket = os.environ.get("SERVER_RELEASE_BUCKET")
    if not bucket:
        return None
    key = {"Bucket": bucket, "Key": f"releases/{os.environ['ENVIRONMENT_NAME']}/android/{target}.apk"}
    storage = boto3.client("s3", config=Config(signature_version="s3v4"))
    try:
        obj = storage.head_object(**key)
    except ClientError as error:
        if error.response["Error"]["Code"] in {"403", "404", "AccessDenied", "NoSuchKey", "NotFound"}:
            return None
        raise
    digest = obj.get("Metadata", {}).get("sha256", "")
    size = obj["ContentLength"]
    if not re.fullmatch("[0-9a-f]{64}", digest) or not 0 < size <= 180 * 1024 * 1024:
        return None
    release = {"versionCode": target, "sha256": digest, "bytes": size}
    if include_url:
        release["url"] = storage.generate_presigned_url("get_object", Params=key, ExpiresIn=300)
    return release


def update_package(principal, device_id, device_authenticated=False):
    if principal.device_id != device_id:
        raise AccessDenied("device_mismatch")
    server = get_owned("DEVICE", device_id, principal.tenant_id)
    if server.get("role") != "GREENHOUSE_SERVER" or server.get("accountId") != principal.account_id:
        raise AccessDenied("server_device")
    target = pending_update(server, int(datetime.now(timezone.utc).timestamp()), server.get("appVersionCode"))
    mode = requested_update_mode(server)
    if not target or mode == "MANUAL":
        raise AccessDenied("no_managed_update")
    if mode in ORDINARY_INSTALL_MODES and server.get("deviceSecretHash") and not device_authenticated:
        raise AccessDenied("device_credential_required")
    release = server_release(target)
    if release and mode in ORDINARY_INSTALL_MODES:
        release["requestedUpdateId"] = server["requestedUpdateId"]
    return response(200, release) if release else response(409, {"error": "release_unavailable"})


def request_server_update(event, principal: Principal, device_id: str):
    require_device_id(device_id)
    require_client_requester(principal)
    server = get_owned("DEVICE", device_id, principal.tenant_id)
    if server.get("accountId") != principal.account_id or server.get("role") != "GREENHOUSE_SERVER":
        raise AccessDenied("not_found")
    if not server.get("enabled") or server.get("communicationSuspended"):
        raise AccessDenied("device_disabled")
    body = json.loads(event.get("body") or "{}")
    target = body.get("versionCode") if isinstance(body, dict) else None
    if type(target) is not int or not FIRST_UPDATE_RECEIVER < target <= 2_100_000_000:
        return response(400, {"error": "invalid_update_version"})
    reported_managed = server.get("managedUpdates") is True
    # Older clients don't send a mode. Bind those requests to the server's
    # current capability as well, retaining their explicit build selection.
    require_managed = body.get("requireManaged", reported_managed)
    if type(require_managed) is not bool:
        return response(400, {"error": "invalid_managed_requirement"})
    if require_managed != reported_managed:
        return response(409, {"error": "server_enrollment_required" if require_managed else "server_enrollment_changed"})
    # A request without the new field must retain its original meaning even
    # when the same ordinary server has subsequently gained install capability.
    mode = body.get("updateMode", "MANAGED" if require_managed else "MANUAL")
    if mode not in ("MANUAL", "MANAGED", *ORDINARY_INSTALL_MODES) or (mode == "MANAGED") != require_managed:
        return response(400, {"error": "invalid_update_mode"})
    if "updateMode" in body and mode != update_mode(server):
        return response(409, {"error": "server_enrollment_changed"})
    installed = int(server.get("appVersionCode", 0))
    if not FIRST_UPDATE_RECEIVER <= installed < target:
        return response(409, {"error": "server_not_eligible"})
    if mode in ORDINARY_INSTALL_MODES or (require_managed and ("requireManaged" in body or "updateMode" in body)):
        latest = latest_server_release()
        if not latest or target != latest["versionCode"]:
            return response(409, {"error": "release_unavailable"})
    elif require_managed and not server_release(target, include_url=False):
        return response(409, {"error": "release_unavailable"})
    now = int(datetime.now(timezone.utc).timestamp())
    ordinary_install = mode in ORDINARY_INSTALL_MODES
    if ordinary_install and mode == requested_update_mode(server) and target == pending_update(server, now, installed):
        # Repeated taps or a retried POST must not replace an installer already in flight.
        return response(202, {"requestedUpdateCode": target, "requestedUpdateId": server["requestedUpdateId"]})
    values = {":target": target, ":expires": now + 7 * 86400,
              ":tenant": principal.tenant_id, ":account": principal.account_id,
              ":server": "GREENHOUSE_SERVER", ":yes": True, ":no": False,
              ":installed": installed, ":managed": require_managed, ":mode": mode}
    capability_condition = same_update_mode_condition(server, values)
    command_expression = ("SET requestedUpdateCode=:target, updateUntil=:expires, updateRequiresManaged=:managed, "
                          "requestedUpdateMode=:mode")
    result = {"requestedUpdateCode": target}
    if ordinary_install:
        command_id = uuid.uuid4().hex
        result["requestedUpdateId"] = command_id
        values[":orderId"] = command_id
        if "requestedUpdateId" in server:
            values[":oldOrderId"] = server["requestedUpdateId"]
            capability_condition += " AND requestedUpdateId=:oldOrderId"
        else:
            capability_condition += " AND attribute_not_exists(requestedUpdateId)"
        command_expression += ", requestedUpdateId=:orderId REMOVE updateStatus"
    else:
        command_expression += " REMOVE updateStatus, requestedUpdateId"
    table.update_item(
        Key={"pk": f"DEVICE#{device_id}", "sk": "METADATA"},
        UpdateExpression=command_expression,
        ConditionExpression=("tenantId=:tenant AND accountId=:account AND #role=:server AND enabled=:yes "
                             "AND (attribute_not_exists(communicationSuspended) OR communicationSuspended=:no) "
                             "AND appVersionCode=:installed AND " +
                             ("managedUpdates=:yes" if require_managed else
                              "(attribute_not_exists(managedUpdates) OR managedUpdates=:no)") + " AND " + capability_condition),
        ExpressionAttributeNames={"#role": "role"},
        ExpressionAttributeValues=values,
    )
    return response(202, result)


def set_device_state(event, principal: Principal, device_id: str):
    require_device_id(device_id)
    require_client_requester(principal)
    target = get_owned("DEVICE", device_id, principal.tenant_id)
    if target.get("accountId") != principal.account_id:
        raise AccessDenied("not_found")
    body = json.loads(event.get("body") or "{}")
    if not isinstance(body.get("enabled"), bool):
        return response(400, {"error": "enabled_boolean_required"})
    enabled = body["enabled"]
    if enabled and not target.get("enabled"):
        raise AccessDenied("fresh_pairing_required")
    now = int(datetime.now(timezone.utc).timestamp())
    expression = "SET enabled=:enabled"
    if enabled:
        expression += " REMOVE revokedAt, revokedBy"
    else:
        expression += ", revokedAt=:now, revokedBy=:requester REMOVE updateStatus, " + ", ".join(UPDATE_ORDER_FIELDS)
    values = {":enabled": enabled, ":tenant": principal.tenant_id, ":account": principal.account_id}
    if not enabled:
        values[":now"] = now
        values[":requester"] = principal.device_id
    table.meta.client.transact_write_items(TransactItems=[
        {"Update": {
            "TableName": table.name,
            "Key": {"pk": f"DEVICE#{device_id}", "sk": "METADATA"},
            "UpdateExpression": expression,
            "ConditionExpression": "tenantId=:tenant AND accountId=:account",
            "ExpressionAttributeValues": values,
        }},
        {"Update": {
            "TableName": table.name,
            "Key": {"pk": f"ACCOUNT#{principal.account_id}", "sk": f"DEVICE#{device_id}"},
            "UpdateExpression": expression,
            "ConditionExpression": "tenantId=:tenant AND accountId=:account",
            "ExpressionAttributeValues": values,
        }},
    ])
    return response(200, {
        "id": device_id, "tenantId": principal.tenant_id, "role": target["role"],
        "enabled": enabled, "communicationSuspended": bool(target.get("communicationSuspended")),
        "clientRole": target.get("clientRole"), "greenhouseId": target.get("greenhouseId"),
    })


def set_device_connection(event, principal: Principal, device_id: str):
    require_device_id(device_id)
    require_client_requester(principal)
    target = get_owned("DEVICE", device_id, principal.tenant_id)
    if target.get("accountId") != principal.account_id or target.get("role") != "GREENHOUSE_SERVER":
        raise AccessDenied("not_found")
    if not target.get("enabled"):
        raise AccessDenied("device_revoked")
    body = json.loads(event.get("body") or "{}")
    if not isinstance(body.get("connected"), bool):
        return response(400, {"error": "connected_boolean_required"})
    suspended = not body["connected"]
    now = int(datetime.now(timezone.utc).timestamp())
    expression = "SET communicationSuspended=:suspended, connectionChangedAt=:now, connectionChangedBy=:requester"
    if suspended:
        expression += " REMOVE updateStatus, " + ", ".join(UPDATE_ORDER_FIELDS)
    values = {
        ":suspended": suspended, ":now": now, ":requester": principal.device_id,
        ":tenant": principal.tenant_id, ":account": principal.account_id,
    }
    table.meta.client.transact_write_items(TransactItems=[
        {"Update": {"TableName": table.name, "Key": {"pk": f"DEVICE#{device_id}", "sk": "METADATA"},
                    "UpdateExpression": expression, "ConditionExpression": "tenantId=:tenant AND accountId=:account AND enabled=:enabled",
                    "ExpressionAttributeValues": {**values, ":enabled": True}}},
        {"Update": {"TableName": table.name, "Key": {"pk": f"ACCOUNT#{principal.account_id}", "sk": f"DEVICE#{device_id}"},
                    "UpdateExpression": expression, "ConditionExpression": "tenantId=:tenant AND accountId=:account AND enabled=:enabled",
                    "ExpressionAttributeValues": {**values, ":enabled": True}}},
    ])
    return response(200, {"id": device_id, "tenantId": principal.tenant_id, "role": target["role"],
                          "enabled": True, "communicationSuspended": suspended,
                          "greenhouseId": target.get("greenhouseId")})


def create_server_invitation(event, principal: Principal):
    require_client_requester(principal)
    body = json.loads(event.get("body") or "{}")
    greenhouse_id = require_resource_id(body.get("greenhouseId", ""))
    greenhouse_name = str(body.get("greenhouseName") or "Greenhouse").strip()[:120] or "Greenhouse"
    replace_device_id = body.get("replaceServerDeviceId")
    if replace_device_id:
        replace_device_id = require_device_id(replace_device_id)
        replaced = get_owned("DEVICE", replace_device_id, principal.tenant_id)
        if replaced.get("accountId") != principal.account_id or replaced.get("role") != "GREENHOUSE_SERVER" or replaced.get("greenhouseId") != greenhouse_id:
            raise AccessDenied("invalid_replacement")
    alias = body.get("planHouseId")
    greenhouse_plan.server_allocation(table, principal, greenhouse_id, alias, greenhouse_name, play_catalog)
    code = secrets.token_urlsafe(24)
    code_hash = pairing_code_hash(code)
    now = int(datetime.now(timezone.utc).timestamp())
    expires_at = now + SERVER_PAIRING_SECONDS
    invitation_id = f"invite-{uuid.uuid4().hex}"
    table.put_item(Item={
        "pk": f"PAIRING#{code_hash}", "sk": "SERVER_INVITATION", "invitationId": invitation_id,
        "tenantId": principal.tenant_id, "accountId": principal.account_id,
        "greenhouseId": greenhouse_id, "greenhouseName": greenhouse_name, "planHouseId": alias,
        "replaceServerDeviceId": replace_device_id, "requestedByDeviceId": principal.device_id,
        "createdAt": now, "expiresAt": expires_at,
    }, ConditionExpression="attribute_not_exists(pk)")
    return response(201, {
        "invitationId": invitation_id, "displayCode": code, "greenhouseId": greenhouse_id,
        "greenhouseName": greenhouse_name, "expiresAt": expires_at,
    })


def request_server_pairing(event):
    body = json.loads(event.get("body") or "{}")
    device_id = require_device_id(body.get("serverDeviceId", ""))
    device_secret = str(body.get("deviceSecret") or "")
    if len(device_secret) < 32 or len(device_secret) > 256:
        return response(400, {"error": "valid_device_secret_required"})
    code_hash = pairing_code_hash(body.get("pairingCode", ""))
    now = int(datetime.now(timezone.utc).timestamp())
    invitation = table.get_item(Key={"pk": f"PAIRING#{code_hash}", "sk": "SERVER_INVITATION"}, ConsistentRead=True).get("Item")
    if invitation and table.get_item(Key={"pk": "ACCOUNT#" + invitation["accountId"], "sk": "METADATA"},
                                ConsistentRead=True).get("Item", {}).get("deletionId"):
        raise AccessDenied("pairing_request_invalid")
    if not invitation or int(invitation.get("expiresAt", 0)) <= now or invitation.get("requestedAt"):
        raise AccessDenied("expired_used_or_invalid_pairing_code")
    request_id = f"request-{uuid.uuid4().hex}"
    request = {
        "pk": f"SERVER_PAIRING#{request_id}", "sk": "METADATA", "requestId": request_id,
        "tenantId": invitation["tenantId"], "accountId": invitation["accountId"],
        "greenhouseId": invitation["greenhouseId"], "greenhouseName": invitation.get("greenhouseName", "Greenhouse"),
        "replaceServerDeviceId": invitation.get("replaceServerDeviceId"), "planHouseId": invitation.get("planHouseId"),
        "serverDeviceId": device_id, "deviceSecretHash": hashlib.sha256(device_secret.encode("utf-8")).hexdigest(),
        "state": "PENDING_APPROVAL", "createdAt": now, "expiresAt": int(invitation["expiresAt"]),
    }
    account_request = {**request, "pk": f"ACCOUNT#{invitation['accountId']}", "sk": f"SERVER_PAIRING#{request_id}"}
    table.meta.client.transact_write_items(TransactItems=[
        {"Update": {
            "TableName": table.name, "Key": {"pk": invitation["pk"], "sk": invitation["sk"]},
            "UpdateExpression": "SET requestedAt=:now, requestId=:request, serverDeviceId=:device",
            "ConditionExpression": "expiresAt>:now AND attribute_not_exists(requestedAt)",
            "ExpressionAttributeValues": {":now": now, ":request": request_id, ":device": device_id},
        }},
        {"Put": {"TableName": table.name, "Item": request, "ConditionExpression": "attribute_not_exists(pk)"}},
        {"Put": {"TableName": table.name, "Item": account_request, "ConditionExpression": "attribute_not_exists(pk)"}},
    ])
    return response(202, {"requestId": request_id, "state": "PENDING_APPROVAL", "expiresAt": request["expiresAt"]})


def list_server_pairing_requests(principal: Principal):
    require_client_requester(principal)
    now = int(datetime.now(timezone.utc).timestamp())
    result = table.query(
        KeyConditionExpression=Key("pk").eq(f"ACCOUNT#{principal.account_id}") & Key("sk").begins_with("SERVER_PAIRING#"),
        ConsistentRead=True,
    )
    requests = [{
        "requestId": item["requestId"], "serverDeviceId": item["serverDeviceId"],
        "greenhouseId": item["greenhouseId"], "greenhouseName": item.get("greenhouseName", "Greenhouse"),
        "replaceServerDeviceId": item.get("replaceServerDeviceId"), "state": item.get("state", "PENDING_APPROVAL"),
        "createdAtEpochMs": int(item.get("createdAt", 0)) * 1000, "expiresAtEpochMs": int(item.get("expiresAt", 0)) * 1000,
    } for item in result.get("Items", []) if item.get("tenantId") == principal.tenant_id and int(item.get("expiresAt", 0)) > now and item.get("state") == "PENDING_APPROVAL"]
    return response(200, {"requests": requests})


def approve_server_pairing(principal: Principal, request_id: str):
    require_client_requester(principal)
    require_resource_id(request_id)
    now = int(datetime.now(timezone.utc).timestamp())
    request = table.get_item(Key={"pk": f"SERVER_PAIRING#{request_id}", "sk": "METADATA"}, ConsistentRead=True).get("Item")
    if not request or request.get("accountId") != principal.account_id or request.get("tenantId") != principal.tenant_id:
        raise AccessDenied("not_found")
    if request.get("state") != "PENDING_APPROVAL" or int(request.get("expiresAt", 0)) <= now:
        raise AccessDenied("expired_used_or_conflicting")
    device_id = request["serverDeviceId"]
    greenhouse_id = request["greenhouseId"]
    existing_device = table.get_item(
        Key={"pk": f"DEVICE#{device_id}", "sk": "METADATA"}, ConsistentRead=True
    ).get("Item")
    if existing_device and (
        existing_device.get("tenantId") != principal.tenant_id
        or existing_device.get("accountId") != principal.account_id
        or existing_device.get("role") != "GREENHOUSE_SERVER"
    ):
        raise AccessDenied("device_owned_by_another_account")
    existing_greenhouse = table.get_item(Key={"pk": f"GREENHOUSE#{greenhouse_id}", "sk": "METADATA"}, ConsistentRead=True).get("Item")
    created_at = int(existing_greenhouse.get("createdAt", now)) if existing_greenhouse else now
    device_created_at = int(existing_device.get("createdAt", now)) if existing_device else now
    device = {
        "pk": f"DEVICE#{device_id}", "sk": "METADATA", "deviceId": device_id,
        "tenantId": principal.tenant_id, "accountId": principal.account_id, "role": "GREENHOUSE_SERVER",
        "greenhouseId": greenhouse_id, "enabled": True, "communicationSuspended": False, "createdAt": device_created_at,
        "deviceSecretHash": request["deviceSecretHash"],
        "adminEntity": "DEVICE", "adminSort": f"{device_created_at:020d}#{device_id}",
    }
    greenhouse = {
        **(existing_greenhouse or {}), "pk": f"GREENHOUSE#{greenhouse_id}", "sk": "METADATA",
        "greenhouseId": greenhouse_id, "tenantId": principal.tenant_id, "accountId": principal.account_id,
        "name": request.get("greenhouseName", "Greenhouse"), "serverDeviceId": device_id, "enabled": True,
        "createdAt": created_at, "updatedAt": now, "adminEntity": "GREENHOUSE",
        "adminSort": f"{created_at:020d}#{greenhouse_id}",
    }
    if existing_device:
        device_write = {"Update": {
            "TableName": table.name, "Key": {"pk": f"DEVICE#{device_id}", "sk": "METADATA"},
            "UpdateExpression": (
                "SET greenhouseId=:greenhouse, enabled=:enabled, communicationSuspended=:connected, "
                "deviceSecretHash=:secret, reauthorizedAt=:now, adminEntity=:entity, adminSort=:sort "
                "REMOVE revokedAt, revokedBy, replacedAt, replacedBy, managedUpdates, updateMode, updateStatus, "
                "archiveCommandId, archiveCommandUntil, archiveCommandState, remoteRecordingReady, "
                "appliedAlertRulesHouse, appliedAlertRulesRevision, sensorTemperatureMode, sensorHumidityMode, "
                "criticalTemperature, criticalAlertedAt, criticalIncidentId, criticalAlertMessage, "
                + ", ".join(UPDATE_ORDER_FIELDS)
            ),
            "ConditionExpression": "tenantId=:tenant AND accountId=:account AND #role=:role",
            "ExpressionAttributeNames": {"#role": "role"},
            "ExpressionAttributeValues": {
                ":greenhouse": greenhouse_id, ":enabled": True, ":connected": False,
                ":secret": request["deviceSecretHash"], ":now": now, ":entity": "DEVICE",
                ":sort": f"{device_created_at:020d}#{device_id}", ":tenant": principal.tenant_id,
                ":account": principal.account_id, ":role": "GREENHOUSE_SERVER",
            },
        }}
    else:
        device_write = {"Put": {
            "TableName": table.name, "Item": device, "ConditionExpression": "attribute_not_exists(pk)"
        }}
    transaction = [
        device_write,
        {"Put": {"TableName": table.name, "Item": greenhouse,
                 "ConditionExpression": "attribute_not_exists(pk) OR (tenantId=:tenant AND accountId=:account)",
                 "ExpressionAttributeValues": {":tenant": principal.tenant_id, ":account": principal.account_id}}},
        {"Put": {"TableName": table.name, "Item": account_device_record(device)}},
        {"Update": {"TableName": table.name, "Key": {"pk": request["pk"], "sk": request["sk"]},
                    "UpdateExpression": "SET #state=:approved, approvedAt=:now, approvedBy=:client",
                    "ConditionExpression": "#state=:pending AND expiresAt>:now", "ExpressionAttributeNames": {"#state": "state"},
                    "ExpressionAttributeValues": {":approved": "APPROVED", ":pending": "PENDING_APPROVAL", ":now": now, ":client": principal.device_id}}},
        {"Update": {"TableName": table.name, "Key": {"pk": f"ACCOUNT#{principal.account_id}", "sk": f"SERVER_PAIRING#{request_id}"},
                    "UpdateExpression": "SET #state=:approved, approvedAt=:now, approvedBy=:client",
                    "ConditionExpression": "#state=:pending AND expiresAt>:now", "ExpressionAttributeNames": {"#state": "state"},
                    "ExpressionAttributeValues": {":approved": "APPROVED", ":pending": "PENDING_APPROVAL", ":now": now, ":client": principal.device_id}}},
    ]
    old_device_id = request.get("replaceServerDeviceId") or (existing_greenhouse or {}).get("serverDeviceId")
    if old_device_id and old_device_id != device_id:
        for key in ({"pk": f"DEVICE#{old_device_id}", "sk": "METADATA"}, {"pk": f"ACCOUNT#{principal.account_id}", "sk": f"DEVICE#{old_device_id}"}):
            transaction.append({"Update": {
                "TableName": table.name, "Key": key, "UpdateExpression": "SET enabled=:disabled, replacedAt=:now, replacedBy=:device",
                "ConditionExpression": "tenantId=:tenant AND accountId=:account",
                "ExpressionAttributeValues": {":disabled": False, ":now": now, ":device": device_id, ":tenant": principal.tenant_id, ":account": principal.account_id},
            }})
    transaction.append(greenhouse_plan.server_allocation(table, principal, greenhouse_id, request.get("planHouseId"),
                                                      greenhouse["name"], play_catalog))
    table.meta.client.transact_write_items(TransactItems=transaction)
    return response(200, {"requestId": request_id, "state": "APPROVED", "serverDeviceId": device_id, "greenhouseId": greenhouse_id})


def server_pairing_status(event):
    body = json.loads(event.get("body") or "{}")
    request_id = require_resource_id(body.get("requestId", ""))
    device_id = require_device_id(body.get("serverDeviceId", ""))
    secret = str(body.get("deviceSecret") or "")
    request = table.get_item(Key={"pk": f"SERVER_PAIRING#{request_id}", "sk": "METADATA"}, ConsistentRead=True).get("Item")
    secret_hash = hashlib.sha256(secret.encode("utf-8")).hexdigest()
    if request and table.get_item(Key={"pk": "ACCOUNT#" + request["accountId"], "sk": "METADATA"},
                                ConsistentRead=True).get("Item", {}).get("deletionId"):
        raise AccessDenied("pairing_request_invalid")
    if not request or request.get("serverDeviceId") != device_id or not hmac.compare_digest(str(request.get("deviceSecretHash", "")), secret_hash):
        raise AccessDenied("pairing_request_invalid")
    now = int(datetime.now(timezone.utc).timestamp())
    state = request.get("state", "PENDING_APPROVAL")
    if state != "APPROVED" and int(request.get("expiresAt", 0)) <= now:
        return response(410, {"error": "pairing_request_expired"})
    body = {"requestId": request_id, "state": state, "expiresAt": int(request.get("expiresAt", 0))}
    if state == "APPROVED":
        body.update({"id": device_id, "tenantId": request["tenantId"], "role": "GREENHOUSE_SERVER", "enabled": True, "communicationSuspended": False, "greenhouseId": request["greenhouseId"]})
    return response(200, body)


def greenhouse_backup(event, principal: Principal, greenhouse_id: str, write: bool, device_authenticated=False):
    greenhouse_id = require_resource_id(greenhouse_id)
    device = require_enabled_requester(principal)
    greenhouse = get_owned("GREENHOUSE", greenhouse_id, principal.tenant_id)
    if greenhouse.get("accountId") != principal.account_id:
        raise AccessDenied("not_found")
    authorized_server = (
        device.get("role") == "GREENHOUSE_SERVER"
        and device.get("greenhouseId") == greenhouse_id
        and greenhouse.get("serverDeviceId") == principal.device_id
    )
    if write and not authorized_server:
        raise AccessDenied("server_device")
    if write and not greenhouse_plan.monitoring_enabled(table, principal, greenhouse_id):
        raise greenhouse_plan.PlanError(409, "greenhouse_paused")
    if not write and device.get("role") != "VIEWER_CLIENT" and not authorized_server:
        raise AccessDenied("authorized_device_required")
    key = {"pk": f"GREENHOUSE#{greenhouse_id}", "sk": "BACKUP"}
    if not write:
        item = table.get_item(Key=key, ConsistentRead=True).get("Item")
        backup = None
        if item:
            if "backupGzip" in item:
                with gzip.GzipFile(fileobj=io.BytesIO(bytes(item["backupGzip"]))) as stream:
                    raw = stream.read(MAX_SNAPSHOT_BYTES + 1)
                if len(raw) > MAX_SNAPSHOT_BYTES:
                    return response(500, {"error": "invalid_saved_backup"})
                backup = json.loads(raw)
            else:
                backup = json.loads(item["backupJson"])
        paused = not greenhouse_plan.monitoring_enabled(table, principal, greenhouse_id)
        if backup and (event.get("queryStringParameters") or {}).get("temperatureOnly") == "true":
            backup = {key: backup[key] for key in ("schema", "preferences", "sensors", "serverHealth") if key in backup}
        if backup and paused:
            backup["monitoringPaused"] = True
        return response(200, {"backup": backup, "updatedAt": int(item.get("updatedAt", 0)) if item else None,
                              **({"monitoringPaused": True} if paused else {})})
    body = json.loads(event.get("body") or "{}")
    backup = body.get("backup")
    if not isinstance(backup, dict) or backup.get("schema") not in {1, 2}:
        return response(400, {"error": "valid_backup_required"})
    encoded = json.dumps(backup, separators=(",", ":"))
    raw = encoded.encode("utf-8")
    if len(raw) > MAX_SNAPSHOT_BYTES:
        return response(413, {"error": "backup_too_large"})
    now = int(datetime.now(timezone.utc).timestamp())
    # DynamoDB rounds writes up to whole KiB. Skip gzip for very small snapshots.
    stored = {"backupJson": encoded}
    if len(raw) >= 1024:
        compressed = gzip.compress(raw, compresslevel=3, mtime=0)
        if len(compressed) < len(raw):
            stored = {"backupGzip": compressed}
    backup_item = {
        **key, "accountId": principal.account_id, "tenantId": principal.tenant_id,
        "greenhouseId": greenhouse_id, **stored, "updatedAt": now,
    }
    sample = (
        sensor_offline.connection_sample(backup, principal.device_id, now)
        if device_authenticated and device.get("deviceSecretHash") else None
    )
    if sample is None:
        table.put_item(Item=backup_item)
    else:
        revision, rules = load_rules(table, principal, greenhouse_id)
        if revision and rules:
            sample = (*sample[:2], rules["offlineAlerts"])
        writes = sensor_offline.writes_for_sample(table, principal, device, backup_item, sample, now)
        if writes:
            table.meta.client.transact_write_items(TransactItems=writes)
    return response(204, {})


def effective_video_entitlement(item: dict, now: int | None = None) -> dict:
    """Apply the administrator video override without mutating billing records."""
    now = now or int(datetime.now(timezone.utc).timestamp())
    effective = dict(item)
    mode = str(item.get("videoAccessOverride") or "SUBSCRIPTION_CONTROLLED")
    override_expires = item.get("videoAccessOverrideExpiresAt")
    if mode == "COMPLIMENTARY" and (override_expires is None or int(override_expires) > now):
        effective.update({
            "plan": "COMPLIMENTARY", "state": "ACTIVE", "source": "COMPLIMENTARY_BACKEND_GRANT",
            "features": sorted(set(item.get("features", [])) | {"REMOTE_LIVE_VIDEO"}),
            "expiresAt": int(override_expires) if override_expires else None,
        })
    elif mode == "DISABLED":
        effective["features"] = [feature for feature in item.get("features", []) if feature != "REMOTE_LIVE_VIDEO"]
    effective["videoAccessMode"] = mode
    return effective


def create_stream_session(event, principal: Principal, greenhouse_id: str):
    body = json.loads(event.get("body") or "{}")
    viewer = get_owned("DEVICE", principal.device_id, principal.tenant_id)
    greenhouse = get_owned("GREENHOUSE", greenhouse_id, principal.tenant_id)
    server = get_owned("DEVICE", greenhouse["serverDeviceId"], principal.tenant_id)
    entitlement = effective_video_entitlement(table.get_item(Key={"pk": f"ACCOUNT#{principal.account_id}", "sk": "ENTITLEMENT"}, ConsistentRead=True).get("Item", {}))
    authorize_stream(principal, viewer, server, greenhouse, entitlement)

    session_id = body.get("requestId")
    if not session_id or len(session_id) > 80:
        return response(400, {"error": "valid requestId required"})
    now = int(datetime.now(timezone.utc).timestamp())
    # A greenhouse currently supports one live viewer. Retire any abandoned request before
    # publishing the new pointer so the server cannot answer a stale UUID while the current
    # viewer waits on a different signaling session.
    retire_other_stream_sessions(principal, server["deviceId"], greenhouse_id, now)
    channel_arn = ensure_channel(greenhouse_id)
    viewer_connection = connection_config(channel_arn, "VIEWER", principal.device_id)
    item = {
        "pk": f"STREAM_SESSION#{session_id}", "sk": "METADATA", "tenantId": principal.tenant_id,
        "accountId": principal.account_id, "greenhouseId": greenhouse_id,
        "viewerDeviceId": principal.device_id, "serverDeviceId": server["deviceId"],
        "signalingChannelArn": channel_arn, "state": "REQUESTED", "createdAt": now,
        "authorizationExpiresAt": now + AUTHORIZATION_LEASE_SECONDS,
        "expiresAt": now + MAXIMUM_SESSION_SECONDS,
        "adminEntity": "STREAM_SESSION", "adminSort": f"{now:020d}#{session_id}",
    }
    table.put_item(Item=item, ConditionExpression="attribute_not_exists(pk)")
    table.put_item(Item={
        "pk": f"DEVICE#{server['deviceId']}", "sk": f"STREAM_SESSION#{session_id}",
        "tenantId": principal.tenant_id, "sessionId": session_id, "greenhouseId": greenhouse_id,
        "viewerDeviceId": principal.device_id, "signalingChannelArn": channel_arn,
        "createdAt": now, "expiresAt": now + PENDING_SESSION_SECONDS,
    })
    return response(201, stream_response(item, viewer_connection, None))


def retire_stream_session_pointer(pointer: dict, session: dict | None, now: int):
    """End a stale session and remove its server queue pointer without deleting history."""
    session_id = pointer.get("sessionId")
    if not session_id:
        return
    if session and session.get("state") != "ENDED":
        table.update_item(
            Key={"pk": session["pk"], "sk": session["sk"]},
            UpdateExpression="SET #state=:state, endedAt=:now, endReason=:reason",
            ExpressionAttributeNames={"#state": "state"},
            ExpressionAttributeValues={":state": "ENDED", ":now": now, ":reason": "SUPERSEDED"},
        )
    table.delete_item(Key={"pk": pointer["pk"], "sk": pointer["sk"]})


def server_stream_pointers(server_device_id: str) -> list[dict]:
    result = table.query(
        KeyConditionExpression=Key("pk").eq(f"DEVICE#{server_device_id}") & Key("sk").begins_with("STREAM_SESSION#"),
        ScanIndexForward=False,
        Limit=50,
    )
    return result.get("Items", [])


def retire_other_stream_sessions(principal: Principal, server_device_id: str, greenhouse_id: str, now: int):
    for pointer in server_stream_pointers(server_device_id):
        session_id = pointer.get("sessionId")
        session = table.get_item(
            Key={"pk": f"STREAM_SESSION#{session_id}", "sk": "METADATA"}, ConsistentRead=True
        ).get("Item") if session_id else None
        if session and session.get("tenantId") != principal.tenant_id:
            continue
        if session and session.get("greenhouseId") != greenhouse_id:
            continue
        retire_stream_session_pointer(pointer, session, now)


def stream_response(item: dict, connection: dict, peer_client_id: str | None):
    return {
        "id": item["pk"].split("#", 1)[1], "greenhouseId": item["greenhouseId"],
        "serverDeviceId": item["serverDeviceId"], "viewerDeviceId": item["viewerDeviceId"],
        "signalingChannelArn": item["signalingChannelArn"], "region": os.environ.get("AWS_REGION", "us-east-1"),
        "iceServers": connection["iceServers"], "expiresAtEpochMs": int(item["expiresAt"]) * 1000,
        "authorizationExpiresAtEpochMs": int(item.get("authorizationExpiresAt", 0)) * 1000,
        "signalingWebSocketUrl": connection["signalingWebSocketUrl"], "peerClientId": peer_client_id,
    }


def participating_session(principal: Principal, session_id: str) -> dict:
    session = table.get_item(Key={"pk": f"STREAM_SESSION#{session_id}", "sk": "METADATA"}, ConsistentRead=True).get("Item")
    if not session or session.get("tenantId") != principal.tenant_id:
        raise AccessDenied("not_found")
    if principal.device_id not in {session.get("viewerDeviceId"), session.get("serverDeviceId")}:
        raise AccessDenied("device_mismatch")
    return session


def authorize_or_check_session_lease(principal: Principal, session: dict, now: int, extend_viewer: bool) -> int:
    if int(session.get("expiresAt", 0)) <= now or session.get("state") == "ENDED":
        raise AccessDenied("session_expired")
    if principal.device_id == session.get("viewerDeviceId"):
        viewer = get_owned("DEVICE", principal.device_id, principal.tenant_id)
        greenhouse = get_owned("GREENHOUSE", session["greenhouseId"], principal.tenant_id)
        server = get_owned("DEVICE", session["serverDeviceId"], principal.tenant_id)
        entitlement_item = effective_video_entitlement(table.get_item(Key={"pk": f"ACCOUNT#{principal.account_id}", "sk": "ENTITLEMENT"}, ConsistentRead=True).get("Item", {}), now)
        authorize_stream(principal, viewer, server, greenhouse, entitlement_item, now)
        authorization_expires_at = now + AUTHORIZATION_LEASE_SECONDS
        if extend_viewer:
            table.update_item(
                Key={"pk": session["pk"], "sk": session["sk"]},
                UpdateExpression="SET authorizationExpiresAt=:expires",
                ConditionExpression="#state<>:ended AND expiresAt>:now",
                ExpressionAttributeNames={"#state": "state"},
                ExpressionAttributeValues={":expires": authorization_expires_at, ":ended": "ENDED", ":now": now},
            )
            session["authorizationExpiresAt"] = authorization_expires_at
        return authorization_expires_at
    server = get_owned("DEVICE", principal.device_id, principal.tenant_id)
    if not server.get("enabled") or server.get("communicationSuspended"):
        raise AccessDenied("device_disabled")
    require_active_session_lease(session, now)
    return int(session["authorizationExpiresAt"])


def renew_stream_lease(principal: Principal, session_id: str):
    now = int(datetime.now(timezone.utc).timestamp())
    session = participating_session(principal, session_id)
    expires_at = authorize_or_check_session_lease(principal, session, now, extend_viewer=True)
    return response(200, {"authorizationExpiresAtEpochMs": expires_at * 1000})


def refresh_stream_connection(principal: Principal, session_id: str):
    now = int(datetime.now(timezone.utc).timestamp())
    session = participating_session(principal, session_id)
    authorize_or_check_session_lease(principal, session, now, extend_viewer=True)
    is_viewer = principal.device_id == session.get("viewerDeviceId")
    role = "VIEWER" if is_viewer else "MASTER"
    client_id = principal.device_id if is_viewer else None
    peer_client_id = None if is_viewer else session["viewerDeviceId"]
    connection = connection_config(session["signalingChannelArn"], role, client_id)
    return response(200, stream_response(session, connection, peer_client_id))


def pending_stream_session(principal: Principal, server_device_id: str):
    if principal.device_id != server_device_id:
        raise AccessDenied("device_mismatch")
    server = get_owned("DEVICE", server_device_id, principal.tenant_id)
    if server.get("role") != "GREENHOUSE_SERVER" or not server.get("enabled") or server.get("communicationSuspended"):
        raise AccessDenied("server_device")
    now = int(datetime.now(timezone.utc).timestamp())
    valid: list[tuple[dict, dict]] = []
    for pointer in server_stream_pointers(server_device_id):
        session_id = pointer.get("sessionId")
        session = table.get_item(
            Key={"pk": f"STREAM_SESSION#{session_id}", "sk": "METADATA"}, ConsistentRead=True
        ).get("Item") if session_id else None
        usable = (
            session
            and session.get("tenantId") == principal.tenant_id
            and session.get("serverDeviceId") == server_device_id
            and session.get("state") != "ENDED"
            and int(session.get("expiresAt", 0)) > now
            and int(pointer.get("expiresAt", 0)) > now
        )
        if usable:
            valid.append((pointer, session))
        elif not session or session.get("tenantId") == principal.tenant_id:
            retire_stream_session_pointer(pointer, session, now)
    if not valid:
        return response(204, {})
    valid.sort(key=lambda pair: int(pair[1].get("createdAt", 0)), reverse=True)
    pending, session = valid[0]
    for stale_pointer, stale_session in valid[1:]:
        retire_stream_session_pointer(stale_pointer, stale_session, now)
    connection = connection_config(session["signalingChannelArn"], "MASTER", None)
    table.update_item(Key={"pk": session["pk"], "sk": session["sk"]}, UpdateExpression="SET #state=:state", ExpressionAttributeNames={"#state": "state"}, ExpressionAttributeValues={":state": "CONNECTING"})
    return response(200, stream_response(session, connection, session["viewerDeviceId"]))


def end_stream_session(principal: Principal, session_id: str):
    session = participating_session(principal, session_id)
    now = int(datetime.now(timezone.utc).timestamp())
    table.update_item(Key={"pk": session["pk"], "sk": session["sk"]}, UpdateExpression="SET #state=:state, endedAt=:now", ExpressionAttributeNames={"#state": "state"}, ExpressionAttributeValues={":state": "ENDED", ":now": now})
    table.delete_item(Key={"pk": f"DEVICE#{session['serverDeviceId']}", "sk": f"STREAM_SESSION#{session_id}"})
    return response(204, {})


def play_catalog(account_id, product_id):
    return {
        "productId": product_id, "basePlanId": "monthly",
        "accountBinding": hashlib.sha256(("greenhouse-play:" + account_id).encode()).hexdigest(),
    }


def play_test_checkout(account_id: str) -> dict | None:
    testers = os.environ.get("PLAY_TEST_ACCOUNT_IDS", "").split(",")
    if account_id not in testers or not os.environ.get("GOOGLE_PLAY_CREDENTIALS_SECRET_ID"):
        return None
    return play_catalog(account_id, "premium_monthly")


def entitlement(principal: Principal):
    item = table.get_item(Key={"pk": f"ACCOUNT#{principal.account_id}", "sk": "ENTITLEMENT"}, ConsistentRead=True).get("Item", {})
    if item.get("accountId") != principal.account_id:
        raise AccessDenied("entitlement_missing")
    effective = effective_video_entitlement(item)
    return response(200, {
        "accountId": principal.account_id, "plan": effective.get("plan", "FREE"), "state": effective.get("state", "EXPIRED"),
        "source": effective.get("source", "NONE"), "features": effective.get("features", []),
        "expiresAt": effective.get("expiresAt"), "verifiedAt": effective.get("verifiedAt", 0),
        "videoAccessMode": effective.get("videoAccessMode", "SUBSCRIPTION_CONTROLLED"),
        "checkout": play_test_checkout(principal.account_id) if effective.get("videoAccessMode") != "DISABLED" else None,
    })


def verify_google_play_subscription(event, principal: Principal):
    require_client_requester(principal)
    checkout = play_test_checkout(principal.account_id)
    if not checkout:
        raise AccessDenied("test_checkout_unavailable")
    body = json.loads(event.get("body") or "{}")
    product_id = str(body.get("productId") or "")[:160]
    purchase_token = str(body.get("purchaseToken") or "")
    if product_id != checkout["productId"] or len(purchase_token) < 16 or len(purchase_token) > 4096:
        return response(400, {"error": "valid_google_play_purchase_required"})
    verification = verify_google_play_purchase(product_id, purchase_token, test_account_binding=checkout["accountBinding"])
    now = int(datetime.now(timezone.utc).timestamp())
    if not verification.get("testPurchase") or verification.get("accountBinding") != checkout["accountBinding"]:
        raise AccessDenied("purchase_not_eligible")
    if not verification["active"] or verification["expiresAt"] <= now:
        return response(409, {"error": "purchase_inactive"})
    state = "ACTIVE"
    features = ["REMOTE_LIVE_VIDEO"]
    account = table.get_item(
        Key={"pk": f"ACCOUNT#{principal.account_id}", "sk": "METADATA"}, ConsistentRead=True
    ).get("Item", {})
    table.update_item(
        Key={"pk": f"ACCOUNT#{principal.account_id}", "sk": "ENTITLEMENT"},
        UpdateExpression=(
            "SET plan=:plan, #state=:state, #source=:source, features=:features, verifiedAt=:now, "
            "expiresAt=:expires, productId=:product, purchaseToken=:token, purchaseTokenHash=:tokenHash, "
            "verificationStatus=:verification, adminEntity=:entity, adminSort=:sort REMOVE verificationError"
        ),
        ConditionExpression="accountId=:account AND tenantId=:tenant",
        ExpressionAttributeNames={"#state": "state", "#source": "source"},
        ExpressionAttributeValues={
            ":plan": "PREMIUM", ":state": state, ":source": "GOOGLE_PLAY_VERIFIED",
            ":features": features, ":now": now, ":expires": verification["expiresAt"],
            ":product": product_id, ":token": purchase_token,
            ":tokenHash": hashlib.sha256(purchase_token.encode("utf-8")).hexdigest(),
            ":verification": "VERIFIED", ":entity": "ENTITLEMENT",
            ":sort": f"{int(account.get('createdAt', now)):020d}#{principal.account_id}",
            ":account": principal.account_id, ":tenant": principal.tenant_id,
        },
    )
    return response(200, {
        "plan": "PREMIUM", "state": state, "source": "GOOGLE_PLAY_VERIFIED",
        "features": features, "verifiedAtEpochMs": now * 1000,
        "expiresAtEpochMs": int(verification["expiresAt"]) * 1000,
    })


def pending_alerts(principal: Principal, include_recovered=False, include_humidity=False, include_sensor_outage_alarms=False):
    device = get_owned("DEVICE", principal.device_id, principal.tenant_id)
    if not device.get("enabled") or device.get("accountId") != principal.account_id:
        raise AccessDenied("device_disabled")
    alerts = []
    server_states = {}
    legacy_temperature_sources = set()
    humidity_policies = {}

    def incident_server(item):
        server_id = item.get("deviceId")
        if not server_id or not item.get("greenhouseId"):
            return None
        if server_id not in server_states:
            server = table.get_item(Key={"pk": f"DEVICE#{server_id}", "sk": "METADATA"}, ConsistentRead=True).get("Item", {})
            server_states[server_id] = server if greenhouse_plan.monitoring_enabled(table, principal, server.get("greenhouseId")) else {}
        server = server_states[server_id]
        if (server.get("tenantId") == principal.tenant_id and server.get("accountId") == principal.account_id
                and server.get("greenhouseId") == item["greenhouseId"] and server.get("role") == "GREENHOUSE_SERVER"
                and server.get("enabled") and not server.get("communicationSuspended")):
            if item.get("type") == HUMIDITY.alert_type:
                generation = enrollment_key(server, server_id)
                if generation not in humidity_policies:
                    humidity_policies[generation] = table.get_item(Key=humidity_policy_key(generation),
                                                                   ConsistentRead=True).get("Item", {})
                policy = humidity_policies[generation]
                if not policy.get("enabled") or item.get("evaluatedAt", 0) <= policy.get("disabledAt", 0):
                    return None
            return server
        return None

    def current_temperature_incident(item, server):
        # The original server rewrote the timestamp on every critical heartbeat.
        # Until that episode resolves, its newest alert (even if acknowledged)
        # is the only candidate. New episodes have an exact ID.
        if not server or not server.get("criticalTemperature") or "criticalAlertedAt" not in server:
            return False
        if server.get("criticalIncidentId"):
            return server["criticalIncidentId"] == item["id"]
        source = item["deviceId"]
        if source in legacy_temperature_sources or item["createdAt"] > server["criticalAlertedAt"]:
            return False
        legacy_temperature_sources.add(source)
        return True

    def alert_payload(item, message):
        return {
            "id": item["id"], "greenhouseId": item.get("greenhouseId"), "deviceId": item.get("deviceId"),
            "type": item["type"], "priority": item["priority"], "message": message,
            "createdAtEpochMs": int(item["createdAt"]) * 1000,
            "requiresAcknowledgement": bool(item.get("requiresAcknowledgement")) or (
                include_sensor_outage_alarms and device.get("role") == "VIEWER_CLIENT"
                and item["type"] == "SENSOR_COMMUNICATION_FAILURE" and bool(item.get("sourceGeneration"))
            ),
            **({"sensorId": item["sensorId"]} if item.get("sensorId") else {}),
        }

    # Query unresolved thermometers directly. An ongoing incident remains discoverable
    # even after hundreds of other sensors have crossed and recovered.
    account_key = f"ACCOUNT#{principal.account_id}"
    houses = {}
    metrics = (TEMPERATURE, HUMIDITY) if include_humidity else (TEMPERATURE,)
    for metric in metrics:
        open_query = {"KeyConditionExpression": Key("pk").eq(account_key) & Key("sk").begins_with(f"OPEN_{metric.key}#"),
                      "ConsistentRead": True, "ScanIndexForward": False}
        while True:
            page = table.query(**open_query)
            for item in page.get("Items", []):
                if (item.get("tenantId") != principal.tenant_id or item.get("accountId") != principal.account_id
                        or not item.get("sensorId") or not item.get("sourceGeneration")):
                    continue
                server = incident_server(item)
                if (server and item.get("type") == metric.alert_type
                        and enrollment_key(server, item["deviceId"]) == item["sourceGeneration"]
                        and current_sensor_house(table, principal, item, houses)):
                    alerts.append(alert_payload(item, item["message"]))
            if not page.get("LastEvaluatedKey"):
                break
            open_query["ExclusiveStartKey"] = page["LastEvaluatedKey"]
        if include_recovered and device.get("role") == "VIEWER_CLIENT":
            active = {a["id"]: index for index, a in enumerate(alerts)}
            now = int(datetime.now(timezone.utc).timestamp())
            for item in recent_recoveries(table, principal, device, now, incident_server, metric):
                payload = alert_payload(item, item["message"])
                payload["resolvedAtEpochMs"] = int(item["resolvedAt"]) * 1000
                if item["id"] in active:
                    alerts[active[item["id"]]] = payload  # It cleared between the two inbox queries.
                else:
                    alerts.append(payload)
    capabilities = {"offlineIncidentsVerified": True, "criticalIncidentsVerified": True, "sensorTemperatureInbox": True}
    if include_humidity:
        capabilities["sensorHumidityInbox"] = True
    sensor_alert_count = len(alerts)
    connection_cutoff = int(time.time()) - sensor_offline.MAX_EVENT_AGE_SECONDS
    exclusive_start_key = None
    for _ in range(MAX_ALERT_QUERY_PAGES):
        query = {
            "KeyConditionExpression": Key("pk").eq(f"ACCOUNT#{principal.account_id}") & Key("sk").begins_with("ALERT#"),
            "ScanIndexForward": False,
            "ConsistentRead": True,
            "Limit": 50,
        }
        if exclusive_start_key:
            query["ExclusiveStartKey"] = exclusive_start_key
        result = table.query(**query)
        for item in result.get("Items", []):
            if item.get("tenantId") != principal.tenant_id or item["type"] == HUMIDITY.alert_type:
                continue  # Humidity is delivered exclusively through the opted-in, verified sensor inbox.
            message = item["message"]
            if item["type"] == "SERVER_OFFLINE":
                server = incident_server(item)
                if not server or server.get("offlineAlertedAt") != item["createdAt"]:
                    continue
            elif item["type"] == "SENSOR_COMMUNICATION_FAILURE" and item.get("sourceGeneration"):
                if item["createdAt"] <= connection_cutoff:
                    continue
                server = incident_server(item)
                if not server or enrollment_key(server, item["deviceId"]) != item["sourceGeneration"]:
                    continue
            elif item["type"] == "CRITICAL_TEMPERATURE":
                if item.get("sensorId"):
                    continue  # Already considered by the active sensor inbox.
                server = incident_server(item)
                if not current_temperature_incident(item, server):
                    continue
                message = server.get("criticalAlertMessage") or LEGACY_TEMPERATURE_MESSAGE
                if server.get("temperatureEvaluated") is False:
                    message += " Waiting for a fresh reading."
            if "acknowledgedAt" in item:
                continue
            alerts.append(alert_payload(item, message))
            if len(alerts) - sensor_alert_count >= 50:
                return response(200, {"alerts": alerts, **capabilities, "complete": False})
        exclusive_start_key = result.get("LastEvaluatedKey")
        if not exclusive_start_key:
            break
    return response(200, {"alerts": alerts, **capabilities, "complete": not exclusive_start_key})


def acknowledge_alert(principal: Principal, alert_id: str):
    require_resource_id(alert_id)
    device = get_owned("DEVICE", principal.device_id, principal.tenant_id)
    if not device.get("enabled") or device.get("accountId") != principal.account_id:
        raise AccessDenied("device_disabled")
    now = int(datetime.now(timezone.utc).timestamp())
    account_key = f"ACCOUNT#{principal.account_id}"
    key = {"pk": account_key, "sk": alert_record_key(alert_id)}
    metric = HUMIDITY if alert_id.startswith("rh-") else TEMPERATURE
    try:
        table.meta.client.transact_write_items(TransactItems=[
            {"Update": {
                "TableName": table.name, "Key": key,
                "UpdateExpression": "SET acknowledgedAt=if_not_exists(acknowledgedAt,:now), acknowledgedBy=if_not_exists(acknowledgedBy,:device)",
                "ConditionExpression": "tenantId=:tenant AND accountId=:account AND attribute_exists(id)",
                "ExpressionAttributeValues": {":now": now, ":device": principal.device_id,
                                              ":tenant": principal.tenant_id, ":account": principal.account_id},
            }},
            {"Delete": {"TableName": table.name, "Key": {"pk": account_key, "sk": f"OPEN_{metric.key}#{alert_id}"}}},
            {"Delete": {"TableName": table.name, "Key": recovery_inbox_key(principal.account_id, alert_id, metric)}},
        ])
    except ClientError as error:
        reasons = error.response.get("CancellationReasons") or []
        if (error.response.get("Error", {}).get("Code") == "TransactionCanceledException"
                and reasons and reasons[0].get("Code") == "ConditionalCheckFailed"):
            return response(409, {"error": "expired_used_or_conflicting"})
        raise
    return response(204, {})


def heartbeat(event, principal: Principal, device_id: str, device_authenticated=False):
    if principal.device_id != device_id:
        raise AccessDenied("device_mismatch")
    device = get_owned("DEVICE", device_id, principal.tenant_id)
    if (device.get("role") != "GREENHOUSE_SERVER" or device.get("accountId") != principal.account_id
            or not device.get("enabled") or device.get("communicationSuspended")):
        raise AccessDenied("server_device")
    body = json.loads(event.get("body") or "{}")
    now = int(datetime.now(timezone.utc).timestamp())
    shard = sum(device_id.encode()) % 16
    monitoring = greenhouse_plan.monitoring_enabled(table, principal, device.get("greenhouseId"))
    sensor_healthy = bool(body.get("sensorConnectionHealthy"))
    critical_temperature = body.get("criticalTemperature") is True
    critical_message = temperature_breach_message(body.get("temperatureBreach"), now)
    evaluated = type(body.get("criticalTemperature")) is bool and body.get("temperatureEvaluated", True) is True
    if "temperatureEvaluated" in body and critical_temperature and not critical_message:
        evaluated = False
    observations = None
    humidity_observations = None
    if monitoring and (TEMPERATURE.readings in body or HUMIDITY.readings in body):
        if body.get("greenhouseId", device.get("greenhouseId")) != device.get("greenhouseId"):
            raise AccessDenied("greenhouse_mismatch")
        if device.get("deviceSecretHash") and not device_authenticated:
            raise AccessDenied("device_credential_required")
        try:
            if TEMPERATURE.readings in body:
                observations = parse_observations(body, now)
            if HUMIDITY.readings in body:
                humidity_observations = parse_observations(body, now, HUMIDITY)
                if type(body.get("humidityAlertsEnabled")) is not bool or (not body["humidityAlertsEnabled"] and body[HUMIDITY.readings]):
                    raise ValueError("invalid_humidity_observations")
        except ValueError as error:
            return response(400, {"error": str(error)})
    app_version = str(body.get("appVersion", ""))[:32]
    sensor_count = body.get("sensorCount")
    sensor_provider = str(body.get("sensorProvider", ""))[:64]
    camera_status = str(body.get("cameraStatus", ""))[:32]
    connection_error = str(body.get("connectionError", ""))[:240]
    battery_percent = body.get("batteryPercent")
    charging = body.get("charging")
    network_type = str(body.get("networkType", ""))[:32]
    wifi_signal = body.get("wifiSignalStrength")
    last_sensor_sync_ms = body.get("lastSensorSyncEpochMs")
    last_data_upload_ms = body.get("lastDataUploadEpochMs")
    set_parts = [
        "lastHeartbeat=:now", "heartbeatShard=:shard", "sensorConnectionHealthy=:sensor",
        "temperatureEvaluated=:evaluated", "adminEntity=:adminEntity", "adminSort=:adminSort",
    ]
    remove_parts = ["offlineAlertedAt"]
    expression_values = {
        ":now": now, ":shard": shard, ":sensor": sensor_healthy,
        ":evaluated": evaluated, ":tenant": principal.tenant_id,
        ":adminEntity": "DEVICE",
        ":adminSort": f"{int(device.get('createdAt', now)):020d}#{device_id}",
    }
    # Readiness is advertised only by the authenticated, actively listening camera service.
    ready_to_record = body.get("remoteRecordingReady") is True and device_authenticated
    set_parts.append("remoteRecordingReady=:captureReady")
    expression_values[":captureReady"] = ready_to_record
    set_parts.extend(["managedUpdates=:managed", "updateMode=:mode"])
    managed = body.get("managedUpdates") is True
    mode = update_mode(body)
    if "updateMode" in body and body["updateMode"] != mode:
        return response(400, {"error": "invalid_update_mode"})
    if mode in ORDINARY_INSTALL_MODES and device.get("deviceSecretHash") and not device_authenticated:
        raise AccessDenied("device_credential_required")
    previously_managed = device.get("managedUpdates") is True
    mode_changed = mode != update_mode(device)
    expression_values[":managed"] = managed
    expression_values[":mode"] = mode
    # Clear the complete old order on enrollment transitions, including legacy
    # orders without a recorded intent. This also covers an order arriving
    # between the strongly consistent read above and this heartbeat write.
    installed = body.get("appVersionCode")
    if type(installed) is int and 0 < installed <= 2_100_000_000:
        set_parts.append("appVersionCode=:build")
        expression_values[":build"] = installed
    else:
        installed = None
        remove_parts.append("appVersionCode")
    target = None if mode_changed else pending_update(device, now, installed)
    order_id = device.get("requestedUpdateId")
    order_condition = ""
    status = body.get("updateStatus")
    progress_states = ("DOWNLOADING", "INSTALLING", "RETRY", "APPROVAL_REQUIRED")
    if mode_changed:
        remove_parts.extend((*UPDATE_ORDER_FIELDS, "updateStatus"))
    elif mode in ORDINARY_INSTALL_MODES:
        if order_id and installed and installed >= device.get("requestedUpdateCode", 0):
            order_condition = " AND requestedUpdateId=:orderId"
            remove_parts.extend((*UPDATE_ORDER_FIELDS, "updateStatus"))
        elif target and order_id and order_id == body.get("updateStatusRequestId") and status in (*progress_states, "DECLINED"):
            # A late confirmation/cancel callback cannot overwrite the next order.
            order_condition = " AND requestedUpdateId=:orderId"
            set_parts.append("updateStatus=:updateStatus")
            expression_values[":updateStatus"] = status
            if status == "DECLINED":
                remove_parts.extend(UPDATE_ORDER_FIELDS)
                target = None
        if order_condition:
            expression_values[":orderId"] = order_id
    elif status in progress_states:
        set_parts.append("updateStatus=:updateStatus")
        expression_values[":updateStatus"] = status
    else:
        remove_parts.append("updateStatus")
    if app_version:
        set_parts.append("appVersion=:appVersion")
        expression_values[":appVersion"] = app_version
    if isinstance(sensor_count, int) and 0 <= sensor_count <= 10000:
        set_parts.append("sensorCount=:sensorCount")
        expression_values[":sensorCount"] = sensor_count
    if sensor_provider:
        set_parts.append("sensorProvider=:sensorProvider")
        expression_values[":sensorProvider"] = sensor_provider
    if camera_status:
        set_parts.append("cameraStatus=:cameraStatus")
        expression_values[":cameraStatus"] = camera_status
    if isinstance(battery_percent, int) and 0 <= battery_percent <= 100:
        set_parts.append("batteryPercent=:batteryPercent")
        expression_values[":batteryPercent"] = battery_percent
    if isinstance(charging, bool):
        set_parts.append("charging=:charging")
        expression_values[":charging"] = charging
    if network_type:
        set_parts.append("networkType=:networkType")
        expression_values[":networkType"] = network_type
    if isinstance(wifi_signal, int) and -127 <= wifi_signal <= 0:
        set_parts.append("wifiSignalStrength=:wifiSignalStrength")
        expression_values[":wifiSignalStrength"] = wifi_signal
    if isinstance(last_sensor_sync_ms, int) and 0 < last_sensor_sync_ms <= (now + 300) * 1000:
        set_parts.append("lastSensorSync=:lastSensorSync")
        expression_values[":lastSensorSync"] = last_sensor_sync_ms // 1000
    if isinstance(last_data_upload_ms, int) and 0 < last_data_upload_ms <= (now + 300) * 1000:
        set_parts.append("lastDataUpload=:lastDataUpload")
        expression_values[":lastDataUpload"] = last_data_upload_ms // 1000
    if connection_error:
        set_parts.append("connectionError=:connectionError")
        expression_values[":connectionError"] = connection_error
    else:
        remove_parts.append("connectionError")
    if sensor_healthy:
        remove_parts.append("sensorAlertedAt")
    else:
        set_parts.append("sensorAlertedAt=:now")
    alert_policy = None
    if "alertRules" in body:
        alert_policy = heartbeat_rules(table, principal, device, device_authenticated, body)
        set_parts.extend(["appliedAlertRulesHouse=:alertHouse", "appliedAlertRulesRevision=:alertRevision"])
        expression_values.update({":alertHouse": device["greenhouseId"], ":alertRevision": alert_policy["appliedRevision"]})
    alert_records = []
    marker_conditions = []
    temperature_delivery = []
    if monitoring and not sensor_healthy and "sensorAlertedAt" not in device:
        marker_conditions.append("attribute_not_exists(sensorAlertedAt)")
        alert_records.append(new_alert(
            account_id=principal.account_id, tenant_id=principal.tenant_id,
            greenhouse_id=device.get("greenhouseId"), device_id=device_id,
            alert_type="SENSOR_COMMUNICATION_FAILURE", created_at=now,
        ))
    if humidity_observations is not None:
        apply_observations(table, principal, device, humidity_observations, now, HUMIDITY,
                           (body["humidityAlertsEnabled"], body["recordedAtEpochMs"]))
        set_parts.append("sensorHumidityMode=:sensorMode")
        expression_values[":sensorMode"] = True
    if observations is not None:
        apply_observations(table, principal, device, observations, now)
        set_parts.append("sensorTemperatureMode=:sensorMode")
        expression_values[":sensorMode"] = True
        # Older reports only named a sensor and the name can be reused. Never transfer a
        # previous acknowledgement to a newly identified thermometer. Empty data cannot
        # retire the legacy incident; wait for an attributable breach or measured recovery.
        has_breach = any(row["direction"] != "NORMAL" for row in observations.values())
        if device.get("criticalAlertedAt") is not None and (has_breach or (observations and evaluated and not critical_temperature)):
            remove_parts.extend(["criticalTemperature", "criticalAlertedAt", "criticalIncidentId", "criticalAlertMessage"])
            marker_conditions.append("criticalAlertedAt=:legacyMarker")
            expression_values[":legacyMarker"] = device["criticalAlertedAt"]
            old_id = device.get("criticalIncidentId")
            if old_id:
                # An identity-less aggregate superseded by individual breaches did
                # not demonstrably recover. Those individual incidents are deliverable.
                if has_breach:
                    temperature_delivery.append({"Delete": {"TableName": table.name,
                        "Key": recovery_inbox_key(principal.account_id, old_id)}})
                else:
                    temperature_delivery.append(record_recovery(table, principal.account_id, old_id, now, "NORMAL"))
    elif monitoring and evaluated and not device.get("sensorTemperatureMode"):
        marker_conditions.append("attribute_not_exists(sensorTemperatureMode)")
        set_parts.append("criticalTemperature=:critical")
        expression_values[":critical"] = critical_temperature
        # Compare the previous episode so a delayed write cannot clear a newer
        # alert or resurrect an episode that recovered during this transaction.
        if device.get("criticalIncidentId"):
            marker_conditions.append("criticalIncidentId=:previousIncident")
            expression_values[":previousIncident"] = device["criticalIncidentId"]
        elif "criticalAlertedAt" in device:
            marker_conditions.append("criticalAlertedAt=:previousMarker AND attribute_not_exists(criticalIncidentId)")
            expression_values[":previousMarker"] = device["criticalAlertedAt"]
        else:
            marker_conditions.append("attribute_not_exists(criticalAlertedAt)")
        if critical_temperature:
            if "criticalAlertedAt" not in device:
                alert = new_alert(account_id=principal.account_id, tenant_id=principal.tenant_id,
                                  greenhouse_id=device.get("greenhouseId"), device_id=device_id,
                                  alert_type="CRITICAL_TEMPERATURE", created_at=now)
                if critical_message:
                    alert["message"] = critical_message
                if critical_message and body.get("temperatureEvaluated") is True and device.get("deviceSecretHash"):
                    alert["sourceGeneration"] = enrollment_key(device, device_id)
                    temperature_delivery.append(track_for_recovery(table, alert))
                alert_records.append(alert)
                set_parts.extend(["criticalAlertedAt=:now", "criticalIncidentId=:incidentId"])
                expression_values[":incidentId"] = alert["id"]
            if critical_message:
                set_parts.append("criticalAlertMessage=:alertMessage")
                expression_values[":alertMessage"] = critical_message
        else:
            if device.get("criticalIncidentId"):
                old_id = device["criticalIncidentId"]
                if body.get("temperatureEvaluated") is True:
                    temperature_delivery.append(record_recovery(table, principal.account_id, old_id, now, "NORMAL"))
                else:
                    temperature_delivery.append({"Delete": {"TableName": table.name,
                        "Key": recovery_inbox_key(principal.account_id, old_id)}})
            remove_parts.extend(["criticalAlertedAt", "criticalIncidentId", "criticalAlertMessage"])
    condition = ("tenantId=:tenant AND accountId=:account AND enabled=:enabled "
                 "AND (attribute_not_exists(communicationSuspended) OR communicationSuspended=:unsuspended)")
    expression_values.update({":account": principal.account_id, ":enabled": True, ":unsuspended": False})
    condition += " AND " + same_update_mode_condition(device, expression_values) + order_condition
    expression_values[":previousManaged"] = previously_managed
    condition += (" AND managedUpdates=:previousManaged" if previously_managed else
                  " AND (attribute_not_exists(managedUpdates) OR managedUpdates=:previousManaged)")
    if alert_policy is not None or observations is not None or humidity_observations is not None or temperature_delivery:
        expression_values[":alertHouse"] = device["greenhouseId"]
        condition += " AND greenhouseId=:alertHouse"
        if device.get("deviceSecretHash"):
            condition += " AND deviceSecretHash=:alertSecretHash"
            expression_values[":alertSecretHash"] = device["deviceSecretHash"]
    if marker_conditions:
        condition += " AND " + " AND ".join(marker_conditions)
    transaction = [{"Update": {
        "TableName": table.name,
        "Key": {"pk": f"DEVICE#{device_id}", "sk": "METADATA"},
        "UpdateExpression": f"SET {', '.join(set_parts)} REMOVE {', '.join(remove_parts)}",
        "ExpressionAttributeValues": expression_values,
        "ConditionExpression": condition,
    }}]
    transaction.extend({"Put": {
        "TableName": table.name, "Item": alert,
        "ConditionExpression": "attribute_not_exists(pk)",
    }} for alert in alert_records)
    transaction.extend(temperature_delivery)
    table.meta.client.transact_write_items(TransactItems=transaction)
    command = {"alertRules": alert_policy} if alert_policy is not None else {}
    if monitoring and ready_to_record and remote_recording.pending_hint(device, now):
        command["remoteRecordingPending"] = True
    if not target:
        return response(200 if command else 204, command)
    command["requestedUpdateCode"] = target
    if requested_update_mode(device) in ORDINARY_INSTALL_MODES:
        command["requestedUpdateMode"] = requested_update_mode(device)
        command["requestedUpdateId"] = order_id
    return response(200, command)


def handler(event, _context):
    try:
        if event.get("requestContext", {}).get("connectionId"):
            return wifi_sensors.socket(event, table, response)
        method = event.get("requestContext", {}).get("http", {}).get("method")
        parts = route_parts(event)
        if method == "POST" and parts == ["v1", "billing", "google-play", "notifications"]:
            return play_notification(event, table=table, catalog_for=play_catalog, response=response)
        if method == "POST" and parts == ["v1", "public-server-pairing", "requests"]:
            return request_server_pairing(event)
        if method == "POST" and parts == ["v1", "public-server-pairing", "status"]:
            return server_pairing_status(event)
        if method == "POST" and parts == ["v1", "bootstrap"]:
            return bootstrap_account(event)
        device_authenticated = len(parts) >= 2 and parts[:2] == ["v1", "device"]
        if device_authenticated:
            parts = ["v1", *parts[2:]]
            principal = device_principal_from(event)
        else:
            principal = principal_from(event)
        if len(parts) == 4 and parts[:2] == ["v1", "recovery"]:
            if os.environ.get("RECOVERY_BACKUP_ENABLED") != "true":
                return response(404, {"error": "not_found"})
            from recovery_api import handle
            claims = event.get("requestContext", {}).get("authorizer", {}).get("jwt", {}).get("claims", {})
            return handle(table, principal, parts[2], parts[3], method, event.get("body"), response,
                          device_authenticated, claims.get("auth_time"))
        if method == "POST" and parts == ["v1", "devices"]:
            if device_authenticated:
                raise AccessDenied("device_route_not_allowed")
            role = json.loads(event.get("body") or "{}").get("role")
            return register_client_device(event, principal) if role == "VIEWER_CLIENT" else register_server_device(event, principal)
        if method == "GET" and parts == ["v1", "devices", "current"]:
            return current_device(principal)
        if len(parts) == 5 and parts[:2] == ["v1", "greenhouses"] and parts[3] == "recordings":
            return archive(event, principal, require_resource_id(parts[2]), parts[4], method,
                           device_authenticated=device_authenticated, table=table, get_owned=get_owned,
                           checkout_for=play_test_checkout, catalog_for=play_catalog, response=response,
                           monitoring_enabled=greenhouse_plan.monitoring_enabled)
        if len(parts) in {2, 3} and parts[:2] == ["v1", "greenhouse-plan"]:
            requester = require_enabled_requester(principal)
            return greenhouse_plan.handle(table, principal, requester, method, parts[2] if len(parts) == 3 else None,
                                          event.get("body"), play_catalog, response, device_authenticated)
        if len(parts) in {4, 5} and parts[:2] == ["v1", "greenhouses"] and parts[3] == "wifi-sensors":
            return wifi_sensors.api(event, table, principal, require_enabled_requester(principal), method, parts, response)
        if device_authenticated and not (
            (method == "GET" and len(parts) == 4 and parts[:2] == ["v1", "devices"] and parts[3] in {"stream-sessions", "update-package"}) or
            (method == "POST" and len(parts) == 4 and parts[:2] == ["v1", "devices"] and parts[3] == "heartbeat") or
            (method in {"POST", "DELETE"} and len(parts) in {3, 4} and parts[:2] == ["v1", "stream-sessions"]) or
            (method == "GET" and parts == ["v1", "alerts"]) or
            (method == "POST" and len(parts) == 4 and parts[:2] == ["v1", "alerts"] and parts[3] == "acknowledge") or
            (method in {"GET", "POST"} and len(parts) == 4 and parts[:2] == ["v1", "greenhouses"] and parts[3] in {"backup", "alert-rules"})
        ):
            raise AccessDenied("device_route_not_allowed")
        if method == "GET" and len(parts) == 4 and parts[:2] == ["v1", "devices"] and parts[3] == "update-package":
            return update_package(principal, parts[2], device_authenticated)
        if method == "GET" and parts == ["v1", "devices"]:
            return list_devices(principal)
        if method == "POST" and len(parts) == 4 and parts[:2] == ["v1", "devices"] and parts[3] == "state":
            return set_device_state(event, principal, parts[2])
        if method == "POST" and len(parts) == 4 and parts[:2] == ["v1", "devices"] and parts[3] == "update-request":
            return request_server_update(event, principal, parts[2])
        if method == "POST" and len(parts) == 4 and parts[:2] == ["v1", "devices"] and parts[3] == "connection":
            return set_device_connection(event, principal, parts[2])
        if method == "POST" and len(parts) == 4 and parts[:2] == ["v1", "devices"] and parts[3] == "pairing-challenges":
            return create_pairing_challenge(principal, parts[2])
        if method == "POST" and parts == ["v1", "pairing-challenges", "claim"]:
            return claim_pairing_challenge(event, principal)
        if method == "POST" and parts == ["v1", "server-pairing", "invitations"]:
            return create_server_invitation(event, principal)
        if method == "GET" and parts == ["v1", "server-pairing", "requests"]:
            return list_server_pairing_requests(principal)
        if method == "POST" and len(parts) == 5 and parts[:3] == ["v1", "server-pairing", "requests"] and parts[4] == "approve":
            return approve_server_pairing(principal, parts[3])
        if method == "POST" and len(parts) == 4 and parts[:2] == ["v1", "greenhouses"] and parts[3] == "stream-sessions":
            return create_stream_session(event, principal, parts[2])
        if method in {"GET", "POST"} and len(parts) == 4 and parts[:2] == ["v1", "greenhouses"] and parts[3] == "alert-rules":
            return greenhouse_rules(table, principal, require_resource_id(parts[2]), require_enabled_requester(principal),
                                    device_authenticated, method == "POST", event.get("body"), response)
        if method in {"GET", "POST"} and len(parts) == 4 and parts[:2] == ["v1", "greenhouses"] and parts[3] == "backup":
            return greenhouse_backup(event, principal, parts[2], write=method == "POST", device_authenticated=device_authenticated)
        if method == "GET" and len(parts) == 4 and parts[:2] == ["v1", "devices"] and parts[3] == "stream-sessions":
            return pending_stream_session(principal, parts[2])
        if method == "DELETE" and len(parts) == 3 and parts[:2] == ["v1", "stream-sessions"]:
            return end_stream_session(principal, parts[2])
        if method == "POST" and len(parts) == 4 and parts[:2] == ["v1", "stream-sessions"] and parts[3] == "lease":
            return renew_stream_lease(principal, parts[2])
        if method == "POST" and len(parts) == 4 and parts[:2] == ["v1", "stream-sessions"] and parts[3] == "connection":
            return refresh_stream_connection(principal, parts[2])
        if method == "GET" and parts == ["v1", "entitlement"]:
            return entitlement(principal)
        if method == "POST" and parts == ["v1", "subscriptions", "google-play", "verify"]:
            return verify_google_play_subscription(event, principal)
        if method == "GET" and parts == ["v1", "alerts"]:
            params = event.get("queryStringParameters") or {}
            return pending_alerts(principal, include_recovered=params.get("includeRecovered") == "true",
                                  include_humidity=params.get("includeHumidity") == "true",
                                  include_sensor_outage_alarms=params.get("includeSensorOutageAlarms") == "true")
        if method == "POST" and len(parts) == 4 and parts[:2] == ["v1", "alerts"] and parts[3] == "acknowledge":
            return acknowledge_alert(principal, parts[2])
        if method == "POST" and len(parts) == 4 and parts[:2] == ["v1", "devices"] and parts[3] == "heartbeat":
            return heartbeat(event, principal, parts[2], device_authenticated)
        return response(404, {"error": "not_found"})
    except greenhouse_plan.PlanError as error:
        return response(error.status, {"error": str(error)})
    except AccessDenied as error:
        print(json.dumps({
            "event": "authorization_denied", "reason": str(error),
            "routeKey": event.get("routeKey", "unknown"),
        }))
        return response(403, {"error": str(error)})
    except ClientError as error:
        aws_error = error.response.get("Error", {})
        if aws_error.get("Code") == "ConditionalCheckFailedException":
            return response(409, {"error": "expired_used_or_conflicting"})
        print(json.dumps({
            "level": "ERROR",
            "event": "aws_dependency_error",
            "route": "/".join(route_parts(event)),
            "code": str(aws_error.get("Code") or "Unknown"),
            "message": str(aws_error.get("Message") or "")[:300],
            "cancellationReasons": [
                {
                    "code": str(reason.get("Code") or "Unknown"),
                    "message": str(reason.get("Message") or "")[:300],
                }
                for reason in error.response.get("CancellationReasons", [])
            ],
        }))
        return response(503, {"error": "dependency_error"})
    except GooglePlayVerificationError as error:
        return response(503, {"error": error.safe_code})
    except Exception:
        return response(500, {"error": "internal_error"})

