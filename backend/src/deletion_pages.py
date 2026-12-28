"""Public request instructions. No identity, storage, or deletion permissions."""
from urllib.parse import quote
import os

CONTACT = "andre@junecity.studio"
PAGES = {
    "GET /delete-account": (
        "Delete account",
        "Request account deletion",
        "Permanently remove your sign-in and the cloud data tied to your account. "
        "Everyone using your account will lose access to its greenhouses. Monitoring and alerts will stop.",
        "Please delete my Greenhouse Studio account and its associated cloud data.",
        "This includes your profile, paired device credentials, greenhouse settings, readings, "
        "alerts, recovery copies, cloud recordings and links to purchases. "
        "Separate accounts keep their own data."
    ),
    "GET /delete-data": (
        "Delete selected data",
        "Request recording deletion",
        "Keep your account and remove individual cloud camera recordings. "
        "Your other recordings, sensor history, devices and subscriptions stay in place.",
        "Please delete only these Greenhouse Studio cloud recordings and keep my account. "
        "Greenhouse, camera, recording dates, times and time zone: ",
        "Include the greenhouse, camera, date, time and time zone for each recording. "
        "We will verify the selection before removing the matching cloud files and recording details."
    )
}


def handler(event, context):
    route = event.get("requestContext", {}).get("routeKey")
    policy = route == "GET /privacy-policy"
    terms = route == "GET /terms-of-service"
    if not policy and not terms and route not in PAGES:
        return {"statusCode": 404, "body": ""}
    title, action, intro, message, details = PAGES.get(route, PAGES["GET /delete-account"])
    if policy:
        title = "Privacy policy"
    base = os.environ["PUBLIC_BASE"]
    mail = f"mailto:{CONTACT}?subject={quote('Greenhouse Studio - ' + title)}&amp;body={quote(message)}"
    content = f"""<p>Effective December 28, 2026</p>
<p>Junecity LLC operates Greenhouse Studio. We use information to monitor your greenhouse, connect your devices, deliver alerts and provide the features you choose. We do not sell your personal information or use your greenhouse readings or recordings to target ads.</p>
<h2>Account and monitoring</h2>
<p>Amazon Cognito handles email sign-in and account verification. We use account, phone, sensor and greenhouse identifiers to authorize access. The collecting phone stores readings, sensor names, timestamps, zones, floor plans, plant targets and alert settings. Depending on setup, our Amazon Web Services (AWS) backend receives greenhouse settings, recovery data, readings, sensor and phone status, alerts and energy usage. Direct Wi-Fi sensors can report independently. Paired phones may view and save this information.</p>
<h2>Permissions and optional features</h2>
<ul><li>Bluetooth and nearby Wi-Fi permissions help find and configure equipment. Android may require location permission to scan. Network credentials are used to connect compatible devices.</li>
<li>Camera access supports pairing codes, live viewing and recording. Local recordings stay on the recording phone unless shared or uploaded. Remote viewing uses authorized connections. If enabled, cloud recording stores clips privately on AWS.</li>
<li>Notifications and background monitoring keep readings, alerts and camera features working when you leave the screen. People who can see your phone may see widgets or lock-screen readings.</li>
<li>Weather requests can send your greenhouse ZIP code and derived coordinates to Open-Meteo or the U.S. National Weather Service. Energy estimates can use public U.S. Energy Information Administration data. Connecting Govee sends your API key and device requests to Govee.</li>
<li>Google Play processes subscription payments. Purchase tokens, dates and subscription status help us verify access. Amazon product links may contain affiliate identifiers. Outside services can receive your IP address and apply their own privacy policies.</li></ul>
<h2>Access, security and retention</h2>
<p>We share information with your authorized devices and service providers as needed to run the app, provide support, protect accounts and meet legal obligations. Authorized administrators can access account and device information for these purposes. Cloud API connections use HTTPS. Some equipment communicates over local HTTP. Protect your network and paired phones.</p>
<p>We keep account information while your account is active. Local sensor history can cover up to 180 days. Cloud recordings have a seven-day expiration policy where available. Database recovery points may retain previous data for up to 35 days. API access logs are kept for 30 days and security audit events normally expire after 365 days. We may retain limited records for legal, billing or security obligations, and use support emails to handle and document requests.</p>
<h2>Your choices</h2>
<p>Change permissions in Android Settings, disconnect devices in the app, or use the deletion links below. Uninstalling does not close your account. Clear local storage and remove exported files separately. Cancel subscriptions through Google Play.</p>
<p>For access, corrections, deletion, or questions about this policy, contact Junecity LLC at <a href="mailto:{CONTACT}">{CONTACT}</a>. We will post changes here with a new effective date.</p>""" if policy else f"""<p>{intro}</p>
<a class="action" href="{mail}">{action}</a>
<p>This opens an email draft. Send it to <a href="mailto:{CONTACT}">{CONTACT}</a> to start your request.</p>
<ol><li>Use the email address you registered with Greenhouse Studio. If you lost access, contact us for help verifying ownership. Never send your password or verification codes.</li>
<li>{details}</li>
<li>Wait for Junecity LLC to verify ownership and confirm the scope and timing by email. You can withdraw your request by replying before deletion begins. Deletion is permanent. Contact us in the same thread for status.</li></ol></section>
<section><h2>What remains</h2>
<p>Google Play subscriptions continue until you cancel them. <a href="https://play.google.com/store/account/subscriptions">Manage subscriptions on Google Play</a>. Google keeps its own transaction records.</p>
<p>Database recovery points can retain earlier data for up to 35 days. Security access logs are retained for 30 days and administrator audit events normally expire after 365 days. Ask us about any additional retention before confirming.</p>
<p>Downloaded files, exports and recordings on phones remain on those devices. To erase local app data, open Android Settings → Apps → Greenhouse Studio → Storage → Clear storage on each phone.</p></section>
"""
    if terms:
        title = "Terms of Service"
        content = f"""<p>These terms apply when you use Greenhouse Studio, operated by Junecity LLC. By using the app, you agree to these terms.</p>
<h2>Accounts and device access</h2>
<p>Use only accounts, greenhouses, sensors and cameras you have permission to access. Protect your sign-in details and pairing codes. Remove access from phones you no longer control. Contact us if you suspect unauthorized access.</p>
<h2>Monitoring and equipment</h2>
<p>Readings, forecasts, alerts and video can be delayed or unavailable because of battery life, equipment, connectivity or phone settings. Check the time of the last reading. Use independent safeguards for heating, cooling and other critical equipment. Greenhouse Studio is not an emergency alarm system.</p>
<h2>Camera use</h2>
<p>Only record or share video where you have permission. Give any required notices and obtain consent where required. Save recordings you need before they expire.</p>
<h2>Subscriptions</h2>
<p>Google Play displays the price and renewal period before purchase. Recurring subscriptions renew until canceled. You can <a href="https://play.google.com/store/account/subscriptions">manage or cancel subscriptions through Google Play</a>. Uninstalling the app or deleting an account does not cancel billing. Refunds are subject to Google Play policies and applicable law.</p>
<h2>Privacy and deletion</h2>
<p>Our <a href="{base}/privacy-policy">privacy policy</a> explains how we handle information. You can request <a href="{base}/delete-data">removal of selected cloud recordings</a> or <a href="{base}/delete-account">deletion of your account and associated data</a>. Account deletion ends access for all devices using that account.</p>
<h2>Questions</h2>
<p>Contact Junecity LLC at <a href="mailto:{CONTACT}">{CONTACT}</a> with questions about these terms. Your rights under applicable consumer law still apply.</p></section>"""
    body = f"""<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>{title} · Greenhouse Studio</title>
<style>
*{{box-sizing:border-box}}body{{background:#0d0e10;color:#fafafa;font:1rem/1.56 system-ui,sans-serif;margin:0}}
main{{max-width:43rem;margin:auto;padding:clamp(1rem,4vw,2rem);overflow-wrap:anywhere}}
header,nav{{display:flex;justify-content:space-between;gap:.7rem;flex-wrap:wrap}}
header span,p,li{{color:#c6c7cb}}header strong{{font-size:1.2rem}}a{{color:#ffb648}}
section{{margin:1rem 0;padding:clamp(1rem,4vw,1.6rem);background:#18191c;border:1px solid #404147;border-radius:1.2rem}}
h1,h2{{line-height:1.2;margin:.25rem 0}}h1{{font-size:clamp(1.7rem,5vw,2.2rem)}}h2{{font-size:1.2rem}}
ol{{padding-left:1.25rem}}li{{margin-bottom:.6rem}}a:focus-visible{{outline:3px solid #82ddff}}
.action{{background:#ffb648;color:#161616;display:block;text-align:center;text-decoration:none;font-weight:700;padding:.9rem;border-radius:.85rem}}
</style></head><body><main>
<header><strong>Greenhouse Studio</strong><span>Junecity LLC</span></header>
<section><h1>{title}</h1>{content}
<nav><a href="{base}/privacy-policy">Privacy policy</a><a href="{base}/delete-account">Delete account</a><a href="{base}/delete-data">Delete selected data</a></nav>
</main></body></html>"""
    return {"statusCode": 200, "body": body, "headers": {
        "content-type": "text/html; charset=utf-8", "cache-control": "private, no-store",
        "content-security-policy": "default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'",
        "referrer-policy": "no-referrer", "x-content-type-options": "nosniff"}}
