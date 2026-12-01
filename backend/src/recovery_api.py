"""Private, versioned disaster recovery. Never use this data for live monitoring."""

import gzip
import hashlib
import json
import re
import time
from decimal import Decimal

from botocore.exceptions import ClientError

import greenhouse_plan
from domain import AccessDenied
from recovery_backup import MAX_SENSORS, WEEK_MS, compact_history, recovery_key

MAX_REQUEST = 2_000_000
MAX_SETUP = 24_000
ID = re.compile(r"[a-zA-Z0-9][a-zA-Z0-9_.:-]{0,199}")
RECENT_SIGN_IN_MS = 5 * 60 * 1000


def _error(status, code):
    return greenhouse_plan.PlanError(status, code)


def _row(table, key):
    return table.get_item(Key=key, ConsistentRead=True).get("Item") or {}


def _number(value, minimum, maximum):
    return type(value) in (int, float) and minimum <= value <= maximum


def _text(value, size):
    return isinstance(value, str) and 1 <= len(value.strip()) <= size and len(value) <= size


def _geometry(points):
    return isinstance(points, list) and len(points) <= 64 and all(
        isinstance(point, list) and len(point) == 2 and all(_number(x, -480, 480) for x in point) for point in points
    )


def _setup(value):
    required = {"name", "lengthFeet", "widthFeet", "fuel", "sensors"}
    optional = {"heightFeet", "shape", "vertices", "attachedLengthFeet", "attachedWidthFeet", "attachedHeightFeet"}
    if not isinstance(value, dict) or not required <= value.keys() or value.keys() - required - optional:
        raise _error(400, "invalid_recovery_setup")
    if (not _text(value["name"], 120) or not _number(value["lengthFeet"], .1, 480)
            or not _number(value["widthFeet"], .1, 480)
            or value["fuel"] not in ("Kwh", "Therm", "Propane", "Wood")):
        raise _error(400, "invalid_recovery_setup")
    if any(value.get(key) is not None and not _number(value[key], .1, 480)
           for key in ("heightFeet", "attachedLengthFeet", "attachedWidthFeet", "attachedHeightFeet")):
        raise _error(400, "invalid_recovery_setup")
    if value.get("shape", "Rectangle") not in ("Rectangle", "LShape", "TShape", "Circle", "Drawn") or not _geometry(value.get("vertices", [])):
        raise _error(400, "invalid_recovery_layout")
    if value.get("shape") == "Drawn" and len(value.get("vertices", [])) < 3:
        raise _error(400, "invalid_recovery_layout")
    sensors = value["sensors"]
    if not isinstance(sensors, list) or len(sensors) > MAX_SENSORS:
        raise _error(400, "invalid_recovery_sensors")
    ids = set()
    for sensor in sensors:
        if (not isinstance(sensor, dict) or not {"id", "name", "model"} <= sensor.keys()
                or sensor.keys() - {"id", "name", "model", "zone", "position"}):
            raise _error(400, "invalid_recovery_sensor")
        sid = sensor["id"]
        if (not isinstance(sid, str) or not ID.fullmatch(sid) or len(sid) > 128 or sid in ids
                or not _text(sensor["name"], 120) or not _text(sensor["model"], 40)
                or ("zone" in sensor and not _text(sensor["zone"], 64))):
            raise _error(400, "invalid_recovery_sensor")
        if "position" in sensor:
            pos = sensor["position"]
            if not isinstance(pos, list) or len(pos) not in (2, 3) or not all(_number(x, 0, 480) for x in pos):
                raise _error(400, "invalid_recovery_sensor")
        ids.add(sid)
    encoded = json.dumps(value, separators=(",", ":"), sort_keys=True, allow_nan=False)
    if len(encoded.encode("utf-8")) > MAX_SETUP:
        raise _error(413, "recovery_setup_too_large")
    return encoded, ids


def _guard(table, key, expected, absent=()):
    names = {f"#n{i}": name for i, name in enumerate([*expected, *absent])}
    values = {f":v{i}": value for i, value in enumerate(expected.values())}
    clauses = [f"#n{i} = :v{i}" for i in range(len(expected))]
    clauses.extend(f"(attribute_not_exists(#n{i}) OR #n{i} = :false)" for i in range(len(expected), len(names)))
    if absent:
        values[":false"] = False
    return {"ConditionCheck": {"TableName": table.name, "Key": key, "ConditionExpression": " AND ".join(clauses),
                               "ExpressionAttributeNames": names, "ExpressionAttributeValues": values}}


def _authorized(table, principal, house_id, device_authenticated):
    owner = {"accountId": principal.account_id, "tenantId": principal.tenant_id}
    account_key = {"pk": f"ACCOUNT#{principal.account_id}", "sk": "METADATA"}
    account = _row(table, account_key)
    if any(account.get(k) != v for k, v in owner.items()) or account.get("state") != "ACTIVE":
        raise AccessDenied("recovery_not_authorized")
    device_key = {"pk": f"DEVICE#{principal.device_id}", "sk": "METADATA"}
    device = _row(table, device_key)
    if any(device.get(k) != v for k, v in owner.items()) or not device.get("enabled") or device.get("communicationSuspended"):
        raise AccessDenied("recovery_not_authorized")
    plan_key = greenhouse_plan.plan_key(principal)
    plan = _row(table, plan_key)
    house = next((row for row in plan.get("houses", []) if row.get("id") == house_id and not row.get("removed")), None)
    if not house or plan.get("tenantId") != principal.tenant_id or not plan.get("revision"):
        raise AccessDenied("recovery_not_authorized")
    guards = [
        _guard(table, account_key, {**owner, "state": "ACTIVE"}),
        _guard(table, device_key, {**owner, "role": device.get("role"), "enabled": True}, ["communicationSuspended"]),
        _guard(table, plan_key, {"tenantId": principal.tenant_id, "revision": plan["revision"]}),
    ]
    host = house.get("serverGreenhouseId") or house.get("hostingGreenhouseId")
    if host:
        house_key = {"pk": f"GREENHOUSE#{host}", "sk": "METADATA"}
        server = _row(table, house_key)
        if (device.get("role") != "GREENHOUSE_SERVER" or not device_authenticated or device.get("greenhouseId") != host
                or not device.get("deviceSecretHash")
                or any(server.get(k) != v for k, v in owner.items()) or not server.get("enabled")
                or server.get("serverDeviceId") != principal.device_id):
            raise AccessDenied("recovery_not_authorized")
        guards[1] = _guard(table, device_key, {**owner, "role": "GREENHOUSE_SERVER", "enabled": True,
                                              "greenhouseId": host, "deviceSecretHash": device["deviceSecretHash"]},
                           ["communicationSuspended"])
        guards.append(_guard(table, house_key, {**owner, "enabled": True, "serverDeviceId": principal.device_id}))
        return owner, guards, True
    if device.get("role") != "VIEWER_CLIENT" or device_authenticated:
        raise AccessDenied("recovery_not_authorized")
    return owner, guards, False


def _status(current, device_id):
    return {"revision": int(current.get("revision", 0)), "lastSavedAtMs": int(current.get("savedAtMs", 0)) or None,
            "thisCollector": current.get("collectorId") == device_id}


def _restore(table, history_key, current, owner, now_ms):
    entry = _row(table, history_key)
    if entry and entry.get("revision") != current.get("revision"):
        raise _error(409, "recovery_changed")
    if not entry or any(entry.get(k) != v for k, v in owner.items()) or int(entry.get("expiresAt", 0)) * 1000 <= now_ms:
        return []
    saved = json.loads(gzip.decompress(bytes(entry["packed"])))
    return [[sensor, *point] for sensor, points in saved.items() for point in points if point[0] > now_ms - WEEK_MS]


def handle(table, principal, house_id, action, method, raw, response, device_authenticated, auth_time=None, *, now_ms=None):
    """Status is read-only. An explicit restore does not change the collector or any local data."""
    now_ms = int(time.time() * 1000) if now_ms is None else now_ms
    if action not in {"status", "restore", "save"} or method != ("POST" if action == "save" else "GET"):
        return response(404, {"error": "not_found"})
    house_id = greenhouse_plan.house_id_of(house_id)
    owner, guards, is_server = _authorized(table, principal, house_id, device_authenticated)
    key = recovery_key(principal.account_id, house_id, "RECOVERY_SETUP")
    hist_key = recovery_key(principal.account_id, house_id, "RECOVERY_READINGS")
    current = _row(table, key)
    if current and any(current.get(k) != v for k, v in owner.items()):
        raise AccessDenied("recovery_not_authorized")
    state = _status(current, principal.device_id)
    if action == "status":
        return response(200, state)
    if action == "restore":
        if not current:
            raise _error(404, "no_cloud_backup")
        readings = _restore(table, hist_key, current, owner, now_ms)
        # Recheck authorization following the fetch, particularly a server revoked during restore.
        _authorized(table, principal, house_id, device_authenticated)
        return response(200, {**state, "setup": json.loads(current["setupJson"]), "readings": readings})
    if not isinstance(raw, str) or len(raw.encode("utf-8")) > MAX_REQUEST:
        raise _error(413, "recovery_request_too_large")
    try:
        body = json.loads(raw)
    except (ValueError, RecursionError):
        raise _error(400, "invalid_recovery_request") from None
    if (not isinstance(body, dict) or set(body) - {"revision", "setup", "readings", "takeOver"}
            or type(body.get("revision")) is not int or type(body.get("takeOver", False)) is not bool):
        raise _error(400, "invalid_recovery_request")
    if body["revision"] != state["revision"]:
        raise _error(409, "recovery_changed")
    if current and not state["thisCollector"]:
        try:
            signed_in = 0 <= now_ms - int(auth_time) * 1000 <= RECENT_SIGN_IN_MS
        except (ValueError, TypeError, OverflowError):
            signed_in = False
        if not body.get("takeOver") or (not is_server and not signed_in):
            raise _error(409, "recovery_collector_confirmation_required")
    setup_json, sensor_ids = _setup(body.get("setup"))
    try:
        packed = compact_history(body.get("readings"), sensor_ids, now_ms)
    except ValueError as error:
        raise _error(413 if str(error) == "recovery_history_too_large" else 400, str(error)) from None
    digest = hashlib.sha256(setup_json.encode() + packed).hexdigest()
    if current.get("digest") == digest and state["thisCollector"]:
        return response(200, state)
    revision = state["revision"] + 1
    metadata = {**key, **owner, "houseId": house_id, "revision": revision, "savedAtMs": now_ms,
                "collectorId": principal.device_id, "setupJson": setup_json, "digest": digest}
    expected = {"ConditionExpression": "attribute_not_exists(pk)"} if not current else {
        "ConditionExpression": "revision=:revision AND tenantId=:tenant AND accountId=:account",
        "ExpressionAttributeValues": {":revision": state["revision"], ":tenant": principal.tenant_id, ":account": principal.account_id},
    }
    grouped = json.loads(gzip.decompress(packed))
    latest = max((points[-1][0] for points in grouped.values()), default=0)
    history = {"Put": {"TableName": table.name, "Item": {**hist_key, **owner, "revision": revision, "packed": packed,
               "expiresAt": (latest + WEEK_MS + 999) // 1000}}} if latest else {"Delete": {"TableName": table.name, "Key": hist_key}}
    try:
        table.meta.client.transact_write_items(TransactItems=[*guards, {"Put": {"TableName": table.name, "Item": metadata, **expected}}, history])
    except ClientError as error:
        if error.response.get("Error", {}).get("Code") in {"TransactionCanceledException", "TransactionConflictException"}:
            raise _error(409, "recovery_changed") from None
        raise
    return response(200, _status(metadata, principal.device_id))
