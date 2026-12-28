"use strict";
// Only the short-lived proof of the login redirect survives navigation. No bearer in storage.
const $ = id => document.getElementById(id);
const panel = $("controls"), message = $("message");
const callback = settings.base + "/delete-" + settings.action;
let token = "", selection = [], choices = [], busy = false;
const encode = bytes => btoa(String.fromCharCode(...bytes)).replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
const random = () => encode(crypto.getRandomValues(new Uint8Array(32)));
const labels = {
    processing: "Request received. Deletion is still in progress.",
    delayed: "Cleanup is delayed and will retry. Contact support with the date of your request if you need help.",
    complete: "Deletion complete for the requested cloud data. See retention and billing information below."
};
function add(tag, label, parent = panel) {
    const node = document.createElement(tag);
    node.textContent = label;
    parent.append(node);
    return node;
}
function button(label, action, style = "") {
    const node = add("button", label);
    node.type = "button";
    node.className = style;
    node.onclick = () => run(action);
}
function start(note = "") {
    token = "";
    selection = [];
    choices = [];
    panel.replaceChildren();
    message.textContent = note;
    button("Sign in to review", login);
}
async function run(action) {
    if (busy) return;
    busy = true;
    message.textContent = "Please wait…";
    try {
        await action();
        if (message.textContent === "Please wait…") message.textContent = "";
    } catch (error) {
        if (error.message === "pending") {
            start("A request is already processing. Use your saved receipt below.");
        } else if (error.message === "reauth") {
            start("Your review expired. Please sign in again.");
        } else {
            message.textContent = "We couldn’t verify the result. Check your receipt if you already confirmed, or try again.";
        }
    } finally { busy = false; }
}
async function request(path, body, authorization) {
    const res = await fetch(settings.base + "/" + path, {method: "POST",
        headers: {"Content-Type": "application/json", Authorization: "Bearer " + authorization},
        credentials: "omit", cache: "no-store", redirect: "error",
        body: JSON.stringify(body), signal: AbortSignal.timeout(25000)});
    const data = await res.json();
    if (data.error === "deletion_in_progress") throw Error("pending");
    if (res.status === 401 || res.status === 409) throw Error("reauth");
    if (!res.ok) throw Error("failed");
    return data;
}
function api(action, body = {}) {
    return request("privacy/" + action, {action: settings.action, ...body}, token);
}
async function login() {
    const verifier = random(), state = random(), nonce = random();
    const challenge = encode(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(verifier))));
    sessionStorage.setItem("privacy-login", JSON.stringify({state, nonce, verifier, callback, at: Date.now()}));
    const params = new URLSearchParams({response_type:"code", client_id:settings.client, redirect_uri:callback,
        scope:"openid", code_challenge_method:"S256", code_challenge:challenge, state, nonce, prompt:"login"});
    location.assign(settings.login + "/oauth2/authorize?" + params);
}
async function returnFromLogin(query) {
    const login = JSON.parse(sessionStorage.getItem("privacy-login") || "null");
    sessionStorage.removeItem("privacy-login");
    if (!login || login.callback !== callback || query.get("state") !== login.state ||
            !query.get("code") || Date.now() - login.at > 600000) throw Error("reauth");
    const result = await fetch(settings.login + "/oauth2/token", {
        method:"POST", credentials:"omit", redirect:"error", cache:"no-store",
        body:new URLSearchParams({grant_type:"authorization_code", client_id:settings.client,
            redirect_uri:callback, code_verifier:login.verifier, code:query.get("code")})});
    if (!result.ok) throw Error("reauth");
    // Bind the TLS token response to this tab. API Gateway verifies the access signature.
    const tokens = await result.json();
    const claims = jwt => JSON.parse(atob(jwt.split(".")[1].replaceAll("-", "+").replaceAll("_", "/")));
    const id = claims(tokens.id_token), access = claims(tokens.access_token);
    if (!login.nonce || id.nonce !== login.nonce || id.aud !== settings.client ||
        !id.sub || id.sub !== access.sub || access.client_id !== settings.client) throw Error("reauth");
    token = tokens.access_token;
    if (settings.action === "account") await review();
    else await list();
}
function cancel() {
    start("Canceled. No deletion was submitted.");
}
function describe(clip) {
    return clip.house + " · " + new Date(clip.time * 1000).toLocaleString() + " · " + clip.id.slice(-10, -4);
}
async function list() {
    const data = await api("list");
    choices = data.clips;
    panel.replaceChildren();
    add("h2", "Cloud recordings · " + choices.length);
    add("p", data.email);
    if (!choices.length) {
        add("p", "No cloud recordings found. Clips saved only on your phone are not listed.");
        button("Retry", list);
    } else {
        const items = add("div", "");
        items.id = "choices";
        const next = add("button", "Review selection (0)");
        next.disabled = true;
        next.onclick = () => run(review);
        for (const clip of choices) {
            const label = add("label", "", items);
            label.className = "clip";
            const box = add("input", "", label);
            box.type = "checkbox";
            box.checked = selection.includes(clip.id);
            box.onchange = () => {
                if (box.checked && selection.length === 25) {
                    box.checked = false;
                    message.textContent = "Choose up to 25 recordings.";
                    return;
                }
                selection = box.checked ? [...selection, clip.id] : selection.filter(x => x !== clip.id);
                update();
            };
            add("span", describe(clip), label);
        }
        function update() {
            next.disabled = !selection.length;
            next.textContent = "Review selection (" + selection.length + ")";
        }
        update();
    }
    button("Cancel", cancel, "secondary");
}
async function review() {
    const reviewed = [...selection];
    const result = await api("review", {selected:reviewed});
    if (result.action !== settings.action || JSON.stringify(result.selected) !== JSON.stringify(reviewed)) throw Error();
    panel.replaceChildren();
    add("h2", "Review · " + result.email);
    if (settings.action === "data") {
        add("p", "Permanently remove these " + reviewed.length + " cloud recordings:");
        const items = add("ul", "");
        for (const clip of choices.filter(c => reviewed.includes(c.id))) add("li", describe(clip), items);
    } else {
        add("p", "You will lose this account, its greenhouses, readings, devices and cloud recordings. Other paired phones on this account will lose access.");
    }
    add("p", "Save this private receipt before submitting. It works for 30 days after completion.");
    const receipt = add("input", "");
    receipt.value = result.receipt;
    receipt.readOnly = true;
    receipt.setAttribute("aria-label", "Private receipt to save");
    button("Copy receipt", async () => {
        receipt.select();
        await navigator.clipboard.writeText(result.receipt);
        message.textContent = "Receipt copied.";
    }, "secondary");
    const acknowledgement = add("label", "");
    acknowledgement.className = "clip";
    const box = add("input", "", acknowledgement);
    box.type = "checkbox";
    add("span", "I saved my receipt and understand deletion is permanent. Google Play subscriptions continue until canceled.", acknowledgement);
    button("Cancel", cancel, "secondary");
    if (settings.action === "data") button("Change selection", list, "secondary");
    button(settings.action === "data" ? "Delete selected recordings" : "Delete account permanently", async () => {
        if (!box.checked) {
            message.textContent = "Confirm the warning before submitting.";
            return;
        }
        const answer = await api("confirm", {receipt:result.receipt, selected:reviewed, confirm:"DELETE"});
        $("receipt").value = result.receipt;
        panel.replaceChildren();
        token = "";
        add("h2", "Request received");
        add("p", labels[answer.status]);
        add("p", "Use Check status below, even after signing out.");
    }, "danger");
    panel.querySelector(".danger").disabled = true;
    box.onchange = () => { panel.querySelector(".danger").disabled = !box.checked; };
    receipt.focus();
}
$("lookup").onsubmit = async event => {
    event.preventDefault();
    $("result").textContent = "Checking…";
    try {
        const receipt = $("receipt").value.trim();
        if (!/^[A-Za-z0-9_-]{43}$/.test(receipt)) throw Error();
        const data = await request("privacy-status", {}, receipt);
        $("result").textContent = labels[data.statusText] || "Status temporarily unavailable.";
    } catch {
        $("result").textContent = "Unable to check. Verify the receipt, retry, or contact support.";
    }
};
window.addEventListener("pagehide", () => { start(); $("receipt").value = ""; $("result").textContent = ""; });
const params = new URLSearchParams(location.search);
history.replaceState(null, "", location.pathname);
start();
if (params.has("code") || params.has("error")) run(() => returnFromLogin(params));
