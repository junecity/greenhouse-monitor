"""Direct Shelly H&T Gen3 enrollment and outbound status reports."""
import hashlib
import hmac
import json
import os
import re
import secrets
import time
from decimal import Decimal

from boto3.dynamodb.conditions import Key
from botocore.exceptions import ClientError

import greenhouse_plan
from domain import AccessDenied, Principal


SOURCE = re.compile(r"shellyhtg3-[a-f0-9]{12}", re.IGNORECASE)
SENSOR = re.compile(r"[a-f0-9]{32}")
TOKEN = re.compile(r"[A-Za-z0-9_-]{43}")
RETENTION_SECONDS = 7 * 24 * 60 * 60


def clock_ms():
    return int(time.time() * 1000)


def get(table, key):
    return table.get_item(Key=key, ConsistentRead=True).get("Item")


def house_scope(principal, house_id):
    return f"WIFI_HOUSE#{principal.account_id}#{house_id}"


def sensor_key(sensor_id):
    return {"pk": f"WIFI_SENSOR#{sensor_id}", "sk": "METADATA"}


def digest(token):
    return hashlib.sha256(token.encode()).hexdigest()


def house_access(table, principal, house_id, requester=None):
    plan = greenhouse_plan.read(table, principal)
    rows = greenhouse_plan.rows_at(plan, clock_ms())
    house = next((row for row in rows if house_id in {row["id"], row.get("serverGreenhouseId")}), None)
    if not house or not house["active"]:
        raise AccessDenied("wifi_greenhouse_unavailable")
    if requester and requester["role"] == "GREENHOUSE_SERVER" and requester.get("greenhouseId") not in {
        house.get("serverGreenhouseId"), house.get("hostingGreenhouseId")
    }:
        raise AccessDenied("wifi_greenhouse_unavailable")
    return house["id"]


def reading_key(time_ms, sensor_id):
    return f"READING#{time_ms:013d}#{sensor_id}"


def sensor_view(row):
    return {"id": row["sk"].split("#", 1)[1], "name": row["name"], "zone": row["zone"],
            **row.get("latest", {})}


def api(event, table, principal, requester, method, parts, response):
    if len(parts) not in {4, 5} or method not in {"GET", "POST", "DELETE"}:
        return response(404, {"error": "not_found"})
    house = house_access(table, principal, greenhouse_plan.house_id_of(parts[2]), requester)
    scope = house_scope(principal, house)
    params = event.get("queryStringParameters") or {}
    now = clock_ms()
    if method == "GET" and len(parts) == 4:
        if params.get("history") == "true":
            start = params.get("after", "")
            if start and not re.fullmatch(r"READING#[0-9]{13}#[a-f0-9]{32}", start):
                return response(400, {"error": "invalid_history_cursor"})
            earliest = f"READING#{now - RETENTION_SECONDS * 1000:013d}#"
            query = {"KeyConditionExpression": Key("pk").eq(scope) & Key("sk").between(earliest, "READING$"),
                     "ConsistentRead": True, "Limit": 500}
            if start >= earliest:
                query["ExclusiveStartKey"] = {"pk": scope, "sk": start}
            page = table.query(**query)
            rows = [{**row["reading"], "id": row["sensorId"], "name": row["name"], "cursor": row["sk"]}
                    for row in page.get("Items", [])]
            return response(200, {"readings": rows, "more": bool(page.get("LastEvaluatedKey"))})
        query = {"KeyConditionExpression": Key("pk").eq(scope) & Key("sk").begins_with("SENSOR#"),
                 "ConsistentRead": True}
        sensors = []
        while True:
            page = table.query(**query)
            sensors += [sensor_view(row) for row in page.get("Items", [])
                        if row.get("latest") or int(row.get("expiresAt", 0)) * 1000 > now]
            if not page.get("LastEvaluatedKey"):
                break
            query["ExclusiveStartKey"] = page["LastEvaluatedKey"]
        return response(200, {"sensors": sensors})
    if method == "POST":
        try:
            args = json.loads(event.get("body") or "{}")
        except ValueError:
            return response(400, {"error": "invalid_body"})
        if not isinstance(args, dict):
            return response(400, {"error": "invalid_body"})
        name = args.get("name")
        zone = args.get("zone")
        if not isinstance(name, str) or not 1 <= len(name.strip()) <= 64 or zone not in {
            "Unassigned", "Zone 1", "Zone 2", "Zone 3", "Zone 4"
        }:
            return response(400, {"error": "invalid_sensor_details"})
        if len(parts) == 5:
            sensor_id = parts[4]
            if not SENSOR.fullmatch(sensor_id):
                return response(404, {"error": "not_found"})
            table.update_item(
                Key={"pk": scope, "sk": f"SENSOR#{sensor_id}"},
                UpdateExpression="SET #name=:name, #zone=:zone",
                ConditionExpression="attribute_exists(pk)",
                ExpressionAttributeNames={"#name": "name", "#zone": "zone"},
                ExpressionAttributeValues={":name": name.strip(), ":zone": zone},
            )
            return response(200, {})
        endpoint = os.environ.get("WIFI_SENSOR_ENDPOINT")
        if not endpoint:
            return response(503, {"error": "wifi_pairing_unavailable"})
        token = secrets.token_urlsafe(32)
        token_hash = digest(token)
        sensor_id = token_hash[:32]
        expires = now // 1000 + 30 * 60
        table.meta.client.transact_write_items(TransactItems=[
            {"Put": {"TableName": table.name, "Item": {**sensor_key(sensor_id), "sensorId": sensor_id,
                "accountId": principal.account_id, "tenantId": principal.tenant_id, "houseId": house,
                "tokenHash": token_hash, "expiresAt": expires}, "ConditionExpression": "attribute_not_exists(pk)"}},
            {"Put": {"TableName": table.name, "Item": {"pk": scope, "sk": f"SENSOR#{sensor_id}",
                "name": name.strip(), "zone": zone, "expiresAt": expires}, "ConditionExpression": "attribute_not_exists(pk)"}},
        ])
        return response(201, {"id": sensor_id, "endpoint": f"{endpoint}?key={token}"})
    if len(parts) == 5 and method == "DELETE" and SENSOR.fullmatch(parts[4]):
        sensor_id = parts[4]
        key = sensor_key(sensor_id)
        saved = get(table, key)
        if not saved or saved["accountId"] != principal.account_id or saved["houseId"] != house:
            return response(204, {})
        table.meta.client.transact_write_items(TransactItems=[
            {"Delete": {"TableName": table.name, "Key": key}},
            {"Delete": {"TableName": table.name, "Key": {"pk": scope, "sk": f"SENSOR#{sensor_id}"}}},
        ])
        return response(204, {})
    return response(404, {"error": "not_found"})


def observation(message, now):
    if not isinstance(message, dict) or message.get("method") not in {"NotifyFullStatus", "NotifyStatus"}:
        return None
    params = message.get("params")
    if not isinstance(params, dict):
        return None
    temperature = params.get("temperature:0")
    humidity = params.get("humidity:0")
    if not isinstance(temperature, dict) or not isinstance(humidity, dict):
        return None
    tc, rh = temperature.get("tC"), humidity.get("rh")
    if type(tc) not in {int, Decimal} or type(rh) not in {int, Decimal}:
        return None
    if not (Decimal("-40") <= tc <= Decimal("85") and Decimal(0) <= rh <= Decimal(100)):
        return None
    timestamp = params.get("ts")
    if type(timestamp) not in {int, Decimal} or not 1_000_000_000 < timestamp < 10_000_000_000:
        return None
    observed = int(timestamp * 1000)
    if not now - 15 * 60_000 <= observed <= now + 30_000:
        return None
    battery = params.get("devicepower:0")
    battery = battery.get("battery") if isinstance(battery, dict) else None
    percent = battery.get("percent") if isinstance(battery, dict) else None
    reading = {"observedAt": observed, "temperatureF": str(tc * Decimal("1.8") + 32), "humidity": str(rh)}
    if type(percent) is int and 0 <= percent <= 100:
        reading["battery"] = percent
    return reading


def socket(event, table, response):
    context = event["requestContext"]
    connection = {"pk": f"WIFI_CONNECTION#{context['connectionId']}", "sk": "METADATA"}
    now = clock_ms()
    if context["eventType"] == "CONNECT":
        params = event.get("queryStringParameters") or {}
        token = params.get("key", "")
        if not isinstance(token, str) or not TOKEN.fullmatch(token):
            return response(403, {})
        token_hash = digest(token)
        sensor_id = token_hash[:32]
        saved = get(table, sensor_key(sensor_id))
        if not saved or int(saved.get("expiresAt", now // 1000 + 1)) * 1000 <= now:
            return response(403, {})
        if not hmac.compare_digest(saved["tokenHash"], token_hash):
            return response(403, {})
        table.put_item(Item={**connection, "sensorId": sensor_id, "expiresAt": now // 1000 + 7200})
        return response(200, {})
    if context["eventType"] == "DISCONNECT":
        table.delete_item(Key=connection)
        return response(200, {})
    raw = event.get("body") or ""
    if len(raw) > 16384 or event.get("isBase64Encoded"):
        return response(400, {})
    try:
        message = json.loads(raw, parse_float=Decimal, parse_constant=lambda _: None)
        reading = observation(message, now)
    except (ValueError, ArithmeticError):
        return response(400, {})
    if not reading:
        return response(200, {})
    source = message.get("src")
    if not isinstance(source, str) or not SOURCE.fullmatch(source):
        return response(400, {})
    link = get(table, connection)
    if not link or int(link["expiresAt"]) * 1000 <= now:
        return response(403, {})
    sensor_id = link["sensorId"]
    key = sensor_key(sensor_id)
    saved = get(table, key)
    if not saved or int(saved.get("expiresAt", now // 1000 + 1)) * 1000 <= now:
        return response(403, {})
    if saved.get("source", source.lower()) != source.lower():
        return response(403, {})
    principal = Principal(saved["accountId"], saved["tenantId"], "")
    account = get(table, {"pk": f"ACCOUNT#{principal.account_id}", "sk": "METADATA"})
    if not account or account.get("state", "ACTIVE") != "ACTIVE":
        return response(403, {})
    house_access(table, principal, saved["houseId"])
    scope = house_scope(principal, saved["houseId"])
    registry = {"pk": scope, "sk": f"SENSOR#{sensor_id}"}
    record = get(table, registry)
    observed = reading["observedAt"]
    previous = int(record.get("latest", {}).get("observedAt", 0)) if record else 0
    if not record or observed - previous < 60_000:
        return response(200, {})
    try:
        table.meta.client.transact_write_items(TransactItems=[
            {"Update": {"TableName": table.name, "Key": key, "UpdateExpression": "SET #source=:source REMOVE expiresAt",
                "ConditionExpression": "attribute_exists(pk) AND (attribute_not_exists(#source) OR #source=:source)",
                "ExpressionAttributeNames": {"#source": "source"}, "ExpressionAttributeValues": {":source": source.lower()}}},
            {"Update": {"TableName": table.name, "Key": registry, "UpdateExpression": "SET latest=:reading, observedAt=:now REMOVE expiresAt",
                "ConditionExpression": "attribute_exists(pk) AND (attribute_not_exists(observedAt) OR observedAt <= :prior)",
                "ExpressionAttributeValues": {":reading": reading, ":now": observed, ":prior": observed - 60_000}}},
            {"Put": {"TableName": table.name, "Item": {"pk": scope, "sk": reading_key(now, sensor_id),
                "sensorId": sensor_id, "name": record["name"], "reading": reading,
                "expiresAt": observed // 1000 + RETENTION_SECONDS}, "ConditionExpression": "attribute_not_exists(pk)"}},
        ])
    except ClientError as error:
        reasons = error.response.get("CancellationReasons", [])
        if not any(reason.get("Code") == "ConditionalCheckFailed" for reason in reasons):
            raise
    return response(200, {})
