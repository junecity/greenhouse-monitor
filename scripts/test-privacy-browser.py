"""Run with Playwright and backend test dependencies, Chrome and synthetic AWS only."""
import base64
import hashlib
import json
import os
from pathlib import Path
import sys
from urllib.parse import parse_qs, urlsplit

os.environ.update(AWS_ACCESS_KEY_ID="testing", AWS_SECRET_ACCESS_KEY="testing",
                  AWS_DEFAULT_REGION="us-east-1", AWS_EC2_METADATA_DISABLED="true")
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "backend/tests"))
from test_privacy import PrivacyTests, ENV, SUB, handler
from playwright.sync_api import sync_playwright, expect


def encode(value):
    return base64.urlsafe_b64encode(value).decode().rstrip("=")


def check(browser, width, action):
    fixture = PrivacyTests()
    fixture.setUp()
    context = browser.new_context(viewport={"width": width, "height": 840}, service_workers="block")
    page = context.new_page()
    page.set_default_timeout(5000)
    callback = ENV["PRIVACY_BASE"] + "/delete-" + action
    auth = {}
    unexpected = []

    def route(request_route):
        req = request_route.request
        url = urlsplit(req.url)
        if url.hostname == "login.invalid" and url.path == "/oauth2/authorize":
            auth.update(parse_qs(url.query))
            assert auth["redirect_uri"] == [callback] and auth["code_challenge_method"] == ["S256"]
            return request_route.fulfill(status=302, headers={"location": callback+"?code=fixture&state="+auth["state"][0]})
        if url.hostname == "login.invalid" and url.path == "/oauth2/token":
            params = parse_qs(req.post_data)
            assert encode(hashlib.sha256(params["code_verifier"][0].encode()).digest()) == auth["code_challenge"][0]
            assert params["redirect_uri"] == [callback]
            def jwt(**claims):
                return "fixture."+encode(json.dumps(dict(sub=SUB, **claims)).encode())+".fixture"
            return request_route.fulfill(json={"access_token": jwt(client_id=ENV["WEB_CLIENT"]),
                "id_token": jwt(nonce=auth["nonce"][0], aud=ENV["WEB_CLIENT"])},
                headers={"Access-Control-Allow-Origin":"https://fixture.invalid"})
        if req.url.split("?")[0] == callback and req.method == "GET":
            result = handler({"requestContext":{"routeKey":"GET /delete-"+action}}, None)
        elif req.url.startswith(ENV["PRIVACY_BASE"] + "/privacy") and req.method == "POST":
            op = "status" if url.path.endswith("-status") else url.path.split("/")[-1]
            event = fixture.request(op, req.post_data_json, receipt=req.headers["authorization"][7:])
            result = handler(event, None)
        else:
            unexpected.append(url.hostname)
            return request_route.abort()
        request_route.fulfill(status=result["statusCode"], headers=result["headers"], body=result["body"])

    try:
        context.route("**/*", route)
        assert page.goto(callback).status == 200
        assert page.evaluate("document.documentElement.scrollWidth <= innerWidth")
        def click(name):
            page.get_by_role("button", name=name, exact=True).click()
        for submit in (False, True):
            click("Sign in to review")
            if action == "data":
                expect(page.locator("#choices input")).to_have_count(2)
                page.locator("#choices input").first.check()
                click("Review selection (1)")
            receipt = page.get_by_label("Private receipt to save").input_value()
            assert page.url == callback
            expect(page.locator(".danger")).to_be_disabled()
            if not submit:
                click("Cancel")
                assert fixture.ledger.query(KeyConditionExpression="pk=:q",
                    ExpressionAttributeValues={":q":"QUEUE"})["Count"] == 0
        page.locator("#controls input[type=checkbox]").last.check()
        page.locator(".danger").click()
        expect(page.locator("#controls")).to_contain_text("Request received")
        click("Check status")
        expect(page.locator("#result")).to_contain_text("in progress")
        fixture.work(receipt)
        click("Check status")
        expect(page.locator("#result")).to_contain_text("Deletion complete")
        assert (SUB in fixture.pool.people) == (action == "data")
        assert not unexpected, unexpected
        print(width, action, "passed")
    finally:
        context.close()
        fixture.doCleanups()


if __name__ == "__main__":
    with sync_playwright() as engine:
        browser = engine.chromium.launch(channel="chrome", headless=True)
        for width in (360, 1280):
            for action in ("data", "account"):
                check(browser, width, action)
        browser.close()
