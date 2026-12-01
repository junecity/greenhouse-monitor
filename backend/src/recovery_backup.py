"""Boundaries for compact greenhouse recovery; live-monitor snapshots remain separate."""
from __future__ import annotations

import gzip
import json
import math
from decimal import Decimal


INTERVAL_MS = 15 * 60 * 1000
WEEK_MS = 7 * 24 * 60 * 60 * 1000
POINTS_PER_SENSOR = WEEK_MS // INTERVAL_MS
MAX_SENSORS = 50
MAX_INPUT_POINTS = 100_000
MAX_COMPRESSED_HISTORY = 256 * 1024
LIGHT_LEVELS = {"Dark", "Twilight", "Bright"}


def recovery_key(account_id, house_id, kind):
    # Keep plain account-directory queries away from settings and readings.
    return {"pk": f"RECOVERY#{account_id}", "sk": f"{kind}#{house_id}"}


def last_recovery_save(table, account_id, tenant_id, house_id):
    item = table.get_item(
        Key=recovery_key(account_id, house_id, "RECOVERY_SETUP"),
        ProjectionExpression="accountId, tenantId, houseId, savedAtMs",
        ConsistentRead=True,
    ).get("Item") or {}
    saved = item.get("savedAtMs")
    if ((item.get("accountId"), item.get("tenantId"), item.get("houseId")) ==
            (account_id, tenant_id, house_id)
            and isinstance(saved, (int, Decimal)) and 0 < saved < 32_503_680_000_000):
        return int(saved) // 1000
    return None


def _finite(value, minimum, maximum):
    return type(value) in (int, float) and minimum <= value <= maximum and math.isfinite(value)


def compact_history(points: list, sensor_ids: set[str], now_ms: int) -> bytes:
    """Pack a bounded rolling week of actual observations, not inferred readings."""
    if type(now_ms) is not int or now_ms < WEEK_MS:
        raise ValueError("invalid_recovery_clock")
    if len(sensor_ids) > MAX_SENSORS or any(not isinstance(sensor, str) or not 1 <= len(sensor) <= 128 for sensor in sensor_ids):
        raise ValueError("invalid_recovery_sensors")
    if not isinstance(points, list) or len(points) > MAX_INPUT_POINTS:
        raise ValueError("invalid_recovery_history")
    earliest = now_ms - WEEK_MS
    slots: dict[str, dict[int, tuple]] = {}
    for point in points:
        if not isinstance(point, list) or len(point) not in (4, 5):
            raise ValueError("invalid_recovery_observation")
        sensor, observed, temperature, humidity, *light = point
        if (not isinstance(sensor, str) or sensor not in sensor_ids or type(observed) is not int
                or observed <= 0 or observed > now_ms or not _finite(temperature, -200, 300)
                or not _finite(humidity, 0, 100)
                or (light and (not isinstance(light[0], str) or light[0] not in LIGHT_LEVELS))):
            raise ValueError("invalid_recovery_observation")
        if observed <= earliest:
            continue
        sensor_slots = slots.setdefault(sensor, {})
        interval = observed // INTERVAL_MS
        row = (observed, round(temperature, 2), round(humidity, 2), *light)
        existing = sensor_slots.get(interval)
        if not existing or observed > existing[0]:
            sensor_slots[interval] = row
        elif observed == existing[0] and existing != row:
            raise ValueError("conflicting_recovery_observation")
    grouped = {
        sensor: [by_slot[interval] for interval in sorted(by_slot)[-POINTS_PER_SENSOR:]]
        for sensor, by_slot in sorted(slots.items())
    }
    wire = json.dumps(grouped, separators=(",", ":"), sort_keys=True, allow_nan=False).encode("utf-8")
    packed = gzip.compress(wire, compresslevel=3, mtime=0)
    if len(packed) > MAX_COMPRESSED_HISTORY:
        raise ValueError("recovery_history_too_large")
    return packed


def last_paired_snapshot(table, account_id: str, tenant_id: str, greenhouse_id: str) -> int | None:
    """Read only the owned snapshot timestamp, never the backup payload."""
    item = table.get_item(
        Key={"pk": f"GREENHOUSE#{greenhouse_id}", "sk": "BACKUP"},
        ProjectionExpression="accountId, tenantId, greenhouseId, updatedAt",
        ConsistentRead=True,
    ).get("Item", {})
    if (item.get("accountId"), item.get("tenantId"), item.get("greenhouseId")) != (account_id, tenant_id, greenhouse_id):
        return None
    timestamp = item.get("updatedAt")
    if (type(timestamp) not in (int, Decimal) or (isinstance(timestamp, Decimal) and not timestamp.is_finite())
            or not 0 < timestamp <= 32_503_680_000):
        return None
    return int(timestamp) if int(timestamp) == timestamp else None
