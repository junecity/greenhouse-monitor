import gzip
import json
import unittest
from decimal import Decimal
from pathlib import Path
import sys
from unittest.mock import Mock

sys.path.insert(0, str(Path(__file__).parents[1] / "src"))

from recovery_backup import (
    INTERVAL_MS, MAX_COMPRESSED_HISTORY, MAX_SENSORS, POINTS_PER_SENSOR, WEEK_MS,
    compact_history, last_paired_snapshot,
)


class RecoveryBoundsTest(unittest.TestCase):
    now = 2000 * WEEK_MS + INTERVAL_MS // 2

    def test_reconnect_keeps_only_real_observations_in_the_rolling_week(self):
        now = self.now
        rows = [["sensor-a", now - WEEK_MS, 51, 40], ["sensor-a", now - 3 * INTERVAL_MS, 51, 40],
                ["sensor-a", now - 1_000, 60.456, 48.5], ["sensor-a", now - 15_000, 57, 44],
                ["sensor-b", now - 3_000, 40, 100, "Dark"]]
        archive = compact_history(rows, {"sensor-a", "sensor-b"}, now)
        self.assertEqual(archive, compact_history(list(reversed(rows)), {"sensor-a", "sensor-b"}, now))
        self.assertEqual(json.loads(gzip.decompress(archive)), {
            "sensor-a": [[now - 3 * INTERVAL_MS, 51, 40], [now - 1_000, 60.46, 48.5]],
            "sensor-b": [[now - 3_000, 40, 100, "Dark"]],
        })

    def test_high_density_backup_keeps_a_hard_size_and_interval_limit(self):
        ids = {f"sensor-{i}" for i in range(MAX_SENSORS)}
        rows = [[sensor, self.now - age * INTERVAL_MS + int(sensor.split("-")[1]) - 200, 60 + age % 12,
                 44 + age % 10] for sensor in sorted(ids) for age in range(POINTS_PER_SENSOR + 1)]
        packed = compact_history(rows, ids, self.now)
        self.assertLessEqual(len(packed), MAX_COMPRESSED_HISTORY)
        self.assertEqual(MAX_SENSORS, len(json.loads(gzip.decompress(packed))))
        self.assertTrue(all(len(rows) == POINTS_PER_SENSOR for rows in json.loads(gzip.decompress(packed)).values()))

    def test_rejects_unknown_sensors_bad_values_and_future_observations(self):
        for sample in [["other", self.now, 60, 48], ["s", self.now, 60, False], ["s", self.now + 1, 58, 51],
                       ["s", self.now, 60, 100.1], ["s", self.now, float("nan"), 20],
                       ["s", self.now, 60, 40, {"apiKey": "not_allowed"}]]:
            with self.subTest(sample=sample), self.assertRaisesRegex(ValueError, "invalid_recovery_observation"):
                compact_history([sample], {"s"}, self.now)

    def test_admin_projection_reads_only_timestamp_and_denies_foreign_or_invalid_rows(self):
        table = Mock()
        valid = {"accountId": "account", "tenantId": "tenant", "greenhouseId": "house", "updatedAt": Decimal(42)}
        for data in ({}, {**valid, "accountId": "foreign"}, {**valid, "tenantId": "foreign"},
                     {**valid, "updatedAt": Decimal("NaN")}, {**valid, "updatedAt": True}):
            table.get_item.return_value = {"Item": data}
            self.assertIsNone(last_paired_snapshot(table, "account", "tenant", "house"))
        table.get_item.return_value = {"Item": valid}
        self.assertEqual(last_paired_snapshot(table, "account", "tenant", "house"), 42)
        table.get_item.assert_called_with(Key={"pk": "GREENHOUSE#house", "sk": "BACKUP"},
                                          ProjectionExpression="accountId, tenantId, greenhouseId, updatedAt", ConsistentRead=True)
