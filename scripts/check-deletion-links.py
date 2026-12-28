"""Verify the deployed SAM outputs and the anonymous, rendered public pages. Requires Playwright."""
import argparse
import json
import subprocess
from urllib.parse import urlsplit

from playwright.sync_api import sync_playwright, expect


def verify(stack, environment, region, profile):
    if not environment or stack != "greenhouse-monitor-" + environment:
        raise ValueError("Unexpected application stack")
    info = json.loads(subprocess.check_output([
        "aws", "cloudformation", "describe-stacks", "--stack-name", stack,
        "--region", region, "--profile", profile, "--output", "json", "--no-cli-pager"
    ]))["Stacks"][0]
    params = {p["ParameterKey"]: p.get("ParameterValue") for p in info["Parameters"]}
    outputs = {v["OutputKey"]: v["OutputValue"] for v in info["Outputs"]}
    if info["StackStatus"] not in ("CREATE_COMPLETE", "UPDATE_COMPLETE") or params["EnvironmentName"] != environment:
        raise ValueError("Stack is not stable in the requested environment")
    base = outputs["ApiUrl"].rstrip("/")
    origin = urlsplit(base)
    if origin.scheme != "https" or origin.path != "/" + environment or not origin.netloc.endswith(
            ".execute-api." + region + ".amazonaws.com") or origin.username or origin.query or origin.fragment:
        raise ValueError("Unexpected regional API or stage")
    links = []
    with sync_playwright() as engine:
        browser = engine.chromium.launch(channel="chrome")
        for suffix, label, title in (("account", "Delete account URL", "Delete account"),
                                     ("data", "Delete data URL", "Delete selected data")):
            target = outputs["Delete"+suffix.title()+"Url"]
            if target != base + "/delete-" + suffix:
                raise ValueError("URL does not match the exact stage")
            for width in (360, 1280):
                page = browser.new_page(viewport={"width": width, "height": 850}, service_workers="block")
                # No ambient session cookies or redirects, including to the main website.
                page.route("**/*", lambda route: route.continue_() if route.request.url == target
                           else route.abort())
                result = page.goto(target, timeout=20000)
                if (result.status != 200 or result.request.redirected_from or page.url != target or
                        result.headers.get("content-type", "").split(";")[0] != "text/html" or
                        "no-store" not in result.headers.get("cache-control", "")):
                    raise ValueError("Invalid anonymous response")
                expect(page.locator("h1")).to_have_text(title)
                for name in ("Greenhouse Studio", "Junecity LLC"):
                    expect(page.get_by_text(name, exact=True).first).to_be_visible()
                button = page.get_by_role("button", name="Sign in to review", exact=True)
                expect(button).to_be_visible()
                expect(button).to_be_enabled()
                if page.evaluate("document.documentElement.scrollWidth > innerWidth"):
                    raise ValueError("Horizontal overflow")
                page.context.close()
            links.append((label, target))
        browser.close()
    for label, url in links:
        print(f"{label}: {url}")
    print("Environment:", environment, "— anonymous checks only")


if __name__ == "__main__":
    cli = argparse.ArgumentParser()
    for name in ("stack", "environment", "region", "profile"):
        cli.add_argument("--" + name, required=True)
    verify(**vars(cli.parse_args()))
