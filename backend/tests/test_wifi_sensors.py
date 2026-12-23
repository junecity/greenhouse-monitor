import json
from unittest.mock import patch
from urllib.parse import parse_qs, urlparse

from test_alert_rules import GreenhouseFixture
from test_app import app, event
import wifi_sensors


class WifiSensorTests(GreenhouseFixture):
    now = 1_800_000_000_000
    source = "shellyhtg3-001122334455"

    def setUp(self):
        super().setUp()
        self.put("ACCOUNT#customer-test", "GREENHOUSE_PLAN", tenantId="tenant-test", revision=1,
                 houses=[{"id": "paired-floor", "free": True, "serverGreenhouseId": self.house},
                         {"id": self.other, "grandfathered": True}])
        for patcher in (patch.object(wifi_sensors, "clock_ms", side_effect=lambda: self.now),
                        patch.dict("os.environ", {"WIFI_SENSOR_ENDPOINT": "wss://example.test/dev"})):
            patcher.start()
            self.addCleanup(patcher.stop)

    def url(self, house=None, sensor=None, server=False):
        return f"/v1{'/device' if server else ''}/greenhouses/{house or self.other}/wifi-sensors" + (
            f"/{sensor}" if sensor else "")

    def pair(self, house=None):
        status, ticket = self.api(self.url(house), {"name": "Propagation bench", "zone": "Zone 1"})
        self.assertEqual(201, status)
        values = {key: value[0] for key, value in parse_qs(urlparse(ticket["endpoint"]).query).items()}
        return ticket["id"], values

    def socket(self, kind, *, params=None, message=None, connection="fixture"):
        request = {"requestContext": {"connectionId": connection, "eventType": kind},
                   "queryStringParameters": params, "body": json.dumps(message)}
        return app.handler(request, None)["statusCode"]

    def reading(self, tc=22.15, rh=58.3, **fields):
        return {"method": "NotifyFullStatus", "src": self.source, **fields,
                "params": {"ts": self.now / 1000, "temperature:0": {"tC": tc},
                           "humidity:0": {"rh": rh}, "devicepower:0": {"battery": {"percent": 93}}}}

    def test_standalone_sensor_reports_without_a_server_and_retains_history(self):
        sensor, params = self.pair()
        expected = {"id": sensor, "name": "Propagation bench", "zone": "Zone 1"}
        self.assertEqual((200, {"sensors": [expected]}), self.api(self.url()))
        self.assertEqual(403, self.socket("CONNECT", params={**params, "key": "X" * 43}))
        self.assertEqual(200, self.socket("CONNECT", params=params))
        self.assertEqual(200, self.socket("MESSAGE", message=self.reading()))
        result = self.api(self.url())[1]["sensors"][0]
        self.assertEqual({**expected, "observedAt": self.now, "temperatureF": "71.870",
                          "humidity": "58.3", "battery": 93}, result)
        self.assertEqual(200, self.socket("MESSAGE", message=self.reading()))
        initial = self.api(self.url(), query={"history": "true"})[1]["readings"]
        self.assertEqual(1, len(initial))
        self.assertEqual(200, self.socket("DISCONNECT"))
        self.now += 300_000
        self.assertEqual(403, self.socket("MESSAGE", message=self.reading()))
        self.assertEqual(200, self.socket("CONNECT", params=params, connection="wake"))
        self.assertEqual(200, self.socket("MESSAGE", message=self.reading(tc=23), connection="wake"))
        later = self.api(self.url(), query={"history": "true", "after": initial[0]["cursor"]})[1]["readings"]
        self.assertEqual([self.now], [row["observedAt"] for row in later])
        self.assertEqual([], self.api(self.url("paired-floor"))[1]["sensors"])

    def test_shared_house_alias_edit_remove_and_reconnect(self):
        sensor, params = self.pair("paired-floor")
        self.assertEqual(200, self.socket("CONNECT", params=params))
        self.assertEqual(200, self.socket("MESSAGE", message=self.reading()))
        server = self.api(self.url(self.house, server=True), server=True)
        self.assertEqual(sensor, server[1]["sensors"][0]["id"])
        self.assertEqual(403, self.api(self.url(server=True), server=True)[0])
        self.assertEqual(200, self.api(self.url("paired-floor", sensor), {"name": "North wall", "zone": "Zone 4"})[0])
        self.assertEqual("North wall", self.api(self.url(self.house))[1]["sensors"][0]["name"])
        request = event(self.url("paired-floor", sensor), "DELETE", device_id=self.client)
        self.assertEqual(204, app.handler(request, None)["statusCode"])
        self.assertEqual(403, self.socket("CONNECT", params=params))
        self.assertEqual(403, self.socket("MESSAGE", message=self.reading()))
        self.assertEqual(1, len(self.api(self.url("paired-floor"), query={"history": "true"})[1]["readings"]))

    def test_invalid_payloads_expired_pairing_and_wrong_sensor(self):
        _, params = self.pair()
        self.assertEqual(200, self.socket("CONNECT", params=params))
        for measurement in (self.reading(tc=True), self.reading(rh=150), self.reading(tc=float("nan"))):
            self.assertEqual(200, self.socket("MESSAGE", message=measurement))
        self.assertNotIn("temperatureF", self.api(self.url())[1]["sensors"][0])
        self.assertEqual(200, self.socket("MESSAGE", message=self.reading()))
        self.now += 300_000
        self.assertEqual(403, self.socket("MESSAGE", message=self.reading(src="shellyhtg3-001122334456")))
        _, waiting = self.pair("paired-floor")
        self.now += 31 * 60_000
        self.assertEqual(403, self.socket("CONNECT", params=waiting))
        self.assertEqual([], self.api(self.url("paired-floor"))[1]["sensors"])
        self.assertEqual(200, self.socket("CONNECT", params=params))

    def test_unrelated_account_and_paused_house_cannot_read_or_ingest(self):
        _, params = self.pair()
        self.assertEqual(200, self.socket("CONNECT", params=params))
        owner = {"accountId": "other-account", "tenantId": "other-tenant"}
        self.put("USER#other-sub", "ACCOUNT", **owner)
        self.put("ACCOUNT#other-account", "METADATA", **owner, state="ACTIVE")
        self.put("DEVICE#other-viewer", "METADATA", **owner, enabled=True, role="VIEWER_CLIENT")
        self.put("ACCOUNT#other-account", "GREENHOUSE_PLAN", tenantId=owner["tenantId"], revision=1,
                 houses=[{"id": self.other, "free": True}])
        req = event(self.url(), "GET", subject="other-sub", device_id="other-viewer")
        self.assertEqual({"sensors": []}, json.loads(app.handler(req, None)["body"]))
        self.put("ACCOUNT#customer-test", "GREENHOUSE_PLAN", tenantId="tenant-test", revision=2,
                 houses=[{"id": self.other}])
        self.assertEqual(403, self.api(self.url())[0])
        self.assertEqual(403, self.socket("MESSAGE", message=self.reading()))
