param(
    [string]$Chrome = "C:/Program Files/Google/Chrome/Application/chrome.exe"
)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$source = Get-Content -LiteralPath (Join-Path $root 'app/src/main/assets/kiosk-dom/dom.js') -Raw
$fixture = @'
<!doctype html>
<meta charset="utf-8">
<div id="root">
    <section id="surface" style="min-height:98vh;background:#999">
        <header id="promo" class="home-household-layout-iot__body"
            style="position:relative;top:17px">Promotion</header>
        <main id="rooms">
            <article class="card"><span class="label">Kitchen</span><strong>23.5 °C</strong></article>
            <article class="card"><span class="label">Hall</span><strong>20 °C</strong></article>
        </main>
    </section>
</div>
<output id="result">PENDING</output>
<script>
const messages = [];
const app = window.IotKioskDom = {postMessage: value => messages.push(JSON.parse(value))};
const fixtureLocation = {protocol: "https:", hostname: "iot.yandex.ru", pathname: "/dashboard",
    href: "https://iot.yandex.ru/dashboard"};
const mode = new URLSearchParams(window.location.search).get("mode");
if (mode === "legacy") CSS.supports = () => false;
(function (location) {
DOM_SOURCE
})(fixtureLocation);
function command(payload) {
    app.onmessage({data: JSON.stringify(payload)});
}
window.addEventListener("load", async () => {
    const result = document.querySelector("#result");
    const check = (condition, label) => { if (!condition) throw new Error(label); };
    const scope = {urlPattern: "https://iot.yandex.ru/dashboard*"};
    const binding = {id: "temperatures", urlPattern: scope.urlPattern, container: "#rooms",
        item: ".card", label: ".label", value: "strong", refreshSec: 60};
    try {
        check(messages.some(event => event.type === "ready"), "bridge handshake");
        command({type: "config", bindings: [binding], rules: [
            {id: "promo", scope, selector: "#promo", action: "hide"},
            {id: "protected", scope, selector: "html,body,#root", action: "hide"}
        ]});
        check(getComputedStyle(document.querySelector("#promo")).display === "none", "CSS rule");
        check(getComputedStyle(document.querySelector("#root")).display !== "none", "protected root");
        const values = messages.find(event => event.type === "bindings").bindings[0].values;
        check(values[0].label === "Kitchen" && values[0].value === "23.5" && values[0].unit === "°C", "binding data");
        command({type: "config", bindings: [], rules: [
            {id: "surface", scope, selector: "#surface", action: "hide"}
        ]});
        check(getComputedStyle(document.querySelector("#surface")).display !== "none", "viewport protection");
        check(messages.some(event => event.type === "rollback"), "rollback notification");
        command({type: "config", bindings: [], rules: [
            {id: "promo", scope, selector: "#promo", action: "remove"}
        ]});
        check(!document.querySelector("#promo"), "remove rule");
        command({type: "config", rules: []});
        check(document.querySelector("#promo"), "undo removal");
        command({type: "picker", enabled: true});
        const event = new PointerEvent("pointerdown", {bubbles: true, cancelable: true});
        document.querySelector("#rooms").dispatchEvent(event);
        const selection = messages.find(value => value.type === "selection");
        check(event.defaultPrevented && selection && selection.bindingSuggestion, "interactive picker");
        command({type: "tree", selector: "#rooms"});
        check(messages.some(value => value.type === "tree" && value.count === 2), "lazy DOM tree");
        const pageOrigin = "https://iot.yandex.ru";
        const promo = document.querySelector("#promo");
        const styleConfig = {
            [pageOrigin]: {enabled: true, css: "#promo { padding: 14px; }"},
            "https://other.example": {enabled: true, css: "#promo { margin: 40px; }"}
        };
        command({type:"config", customStyles:styleConfig});
        check(getComputedStyle(promo).marginTop === "0px", "other-origin CSS excluded");
        const ready = messages.find(value => value.type === "ready");
        check(ready.customCss === (mode !== "legacy"), "CSS capability");
        if (mode !== "legacy") {
            command({type:"cssPreview", origin:pageOrigin,
                css:".home-household-layout-iot__body {top:0 !important; }"});
            check(getComputedStyle(promo).top === "0px", "exact user CSS overrides inline top");
            command({type:"cssCancel"});
            check(getComputedStyle(promo).top === "17px", "cancel restores inline top");
            check(getComputedStyle(promo).paddingTop === "14px", "saved scoped CSS");
            command({type:"cssPreview", origin:pageOrigin, css:"#promo { padding: 21px; }"});
            check(getComputedStyle(promo).paddingTop === "21px", "preview CSS");
            command({type:"cssPreview", origin:"https://another.example", css:"#promo { padding: 44px; }"});
            check(getComputedStyle(promo).paddingTop === "21px", "foreign preview blocked");
            for (const unsafe of [
                "#promo { background: url(https://example.invalid/a); }",
                "#promo { color: u\\72l(https://example.invalid/a); }",
                "@import 'https://example.invalid/a.css';"
            ]) {
                command({type:"cssPreview", origin:pageOrigin, css:unsafe});
                check(getComputedStyle(promo).paddingTop === "21px", "network CSS blocked");
            }
            command({type:"cssCancel"});
            check(getComputedStyle(promo).paddingTop === "14px", "discard CSS preview");
            command({type:"cssPreview", origin:pageOrigin, css:"#promo { padding: 21px; }"});
            fixtureLocation.href = pageOrigin + "/other";
            fixtureLocation.pathname = "/other";
            window.dispatchEvent(new PopStateEvent("popstate"));
            await new Promise(resolve => requestAnimationFrame(resolve));
            check(getComputedStyle(promo).paddingTop === "14px", "route change drops CSS preview");
        } else {
            check(getComputedStyle(promo).paddingTop === "0px", "legacy custom CSS disabled");
        }
        const secret = document.createElement("input");
        secret.type = "password";
        secret.value = "private";
        document.body.appendChild(secret);
        const previous = messages.length;
        command({type: "config", bindings: [binding], customStyles:styleConfig});
        command({type: "select", selector: "#rooms"});
        command({type: "tree", selector: "#rooms"});
        check(messages.slice(previous).every(event => event.type === "styleCapability" && !event.customCss),
            "suppress DOM observations on auth form");
        check(getComputedStyle(promo).paddingTop === "0px", "auth disables custom CSS");
        secret.remove();
        fixtureLocation.href = pageOrigin + "/dashboard";
        fixtureLocation.pathname = "/dashboard";
        window.dispatchEvent(new PopStateEvent("popstate"));
        command({type:"visibility", visible:false});
        Object.defineProperty(document, "hidden", {configurable:true, value:true});
        let clock = Date.now();
        let delayed = null;
        const previousNow = Date.now;
        const previousSetTimeout = window.setTimeout;
        const previousClearTimeout = window.clearTimeout;
        Date.now = () => clock;
        window.setTimeout = (run, delay) => { delayed = {run, delay}; return 1; };
        window.clearTimeout = () => { delayed = null; };
        const polls = () => messages.filter(event => event.type === "bindings").length;
        const formerly = polls();
        command({type:"config", visible:true, saverIntervalSec:10, bindings:[binding],
            rules:[{id:"promo",scope,selector:"#promo",action:"hide"}]});
        check(polls() === formerly + 1 && delayed === null, "saver polls hidden DOM without a browser timer");
        check(getComputedStyle(promo).display !== "none", "saver skips hiding rules");
        command({type:"visibility", visible:true, saverIntervalSec:10});
        check(polls() === formerly + 1, "same saver mode does not duplicate polls");
        clock += 10000;
        command({type:"sampleSensors"});
        check(polls() === formerly + 2 && delayed === null, "native saver pulse overrides binding cadence");
        command({type:"picker", enabled:true});
        const saverPick = new PointerEvent("pointerdown", {bubbles:true, cancelable:true});
        promo.dispatchEvent(saverPick);
        check(!saverPick.defaultPrevented, "saver does not enable picker");
        command({type:"visibility", visible:false});
        command({type:"sampleSensors"});
        check(polls() === formerly + 2, "late saver pulse ignored after pausing");
        check(delayed === null, "pause cancels saver poll");
        command({type:"visibility", visible:true});
        check(polls() === formerly + 2 && delayed === null, "normal mode respects hidden DOM");
        Date.now = previousNow;
        window.setTimeout = previousSetTimeout;
        window.clearTimeout = previousClearTimeout;
        delete document.hidden;
        Object.assign(fixtureLocation, {hostname:"yandex.ru", pathname:"/iot", href:"https://yandex.ru/iot"});
        const header = document.createElement("section");
        header.style.cssText = "position:fixed;inset:0 auto auto 0;width:180px;height:80px;z-index:9999";
        const surface = header.appendChild(document.createElement("div"));
        surface.className = "home-household-layout-iot__body";
        surface.style.cssText = "height:100%;border-radius:2rem 2rem 0 0;background:#20212a";
        const card = surface.appendChild(document.createElement("button"));
        card.style.cssText = "position:absolute;left:45px;top:15px;border-radius:20px";
        document.body.appendChild(header);
        command({type:"config", bindings:[], visible:true});
        for (const theme of ["rgb(30, 32, 41)", "rgb(247, 248, 249)"]) {
            surface.style.backgroundColor = theme;
            for (const backdrop of ["black", "white"]) {
                header.style.backgroundColor = backdrop;
                check(document.elementFromPoint(1,1) === surface && document.elementFromPoint(178,1) === surface &&
                    getComputedStyle(surface).backgroundColor === theme, "dashboard paints both corners with its theme");
            }
        }
        check(getComputedStyle(card).borderTopLeftRadius === "20px", "card radius preserved");
        Object.assign(fixtureLocation, {pathname:"/outside", href:"https://yandex.ru/outside"});
        command({type:"config", bindings:[], visible:true});
        check(document.elementFromPoint(1,1) === header, "other Yandex pages retain original shape");
        header.remove();
        Object.assign(fixtureLocation, {pathname:"/iot", href:"https://yandex.ru/iot"});
        const oldBinding = {id:"old-rooms", urlPattern:"https://yandex.ru/iot/*",
            container:"#missing > div:nth-of-type(3)", item:":scope > div",
            label:":scope > div:nth-of-type(1)", value:":scope > div:nth-of-type(2)"};
        const readLegacy = id => {
            const start = messages.length;
            command({type:"config", visible:true, saverIntervalSec:10, bindings:[{...oldBinding,id}]});
            return messages.slice(start).find(entry => entry.type === "bindings")?.bindings[0].values || [];
        };
        check(readLegacy("moved")[0]?.label === "Kitchen", "recover rooms on dashboard root");
        document.querySelector("#rooms strong").textContent = "24.1 °C";
        check(readLegacy("updated")[0]?.value === "24.1 °C", "read new sensor value");
        const secondTable = document.querySelector("#rooms").cloneNode(true);
        secondTable.removeAttribute("id");
        document.querySelector("#surface").appendChild(secondTable);
        check(readLegacy("ambiguous").length === 0, "avoid ambiguous room lists");
        result.textContent = "PASS";
    } catch (error) {
        result.textContent = "FAIL " + error.message;
    }
});
</script>
'@

$sandbox = Join-Path ([System.IO.Path]::GetTempPath()) "iotkiosk-dom-$([guid]::NewGuid())"
New-Item -ItemType Directory -Path $sandbox | Out-Null
$fixturePath = Join-Path $sandbox 'fixture.html'
$fixture.Replace('DOM_SOURCE', $source) | Set-Content -LiteralPath $fixturePath -Encoding utf8
$url = ([uri]$fixturePath).AbsoluteUri

try {
    foreach ($mode in @('current', 'legacy')) {
        $profile = Join-Path $sandbox "profile-$mode"
        $output = Join-Path $sandbox "out-$mode.txt"
        $errors = Join-Path $sandbox "err-$mode.txt"
        $chromeProcess = Start-Process -FilePath $Chrome -WindowStyle Hidden -PassThru -RedirectStandardOutput $output -RedirectStandardError $errors -ArgumentList @(
            '--headless', '--disable-gpu', '--no-first-run', '--disable-background-networking',
            "--user-data-dir=`"$profile`"", '--dump-dom', '--virtual-time-budget=5000', "$($url)?mode=$mode"
        )
        if (!$chromeProcess.WaitForExit(30000)) {
            $chromeProcess.Kill()
            throw "Chromium fixture timed out ($mode)"
        }
        $html = Get-Content -LiteralPath $output -Raw
        if ($html -notmatch '<output id="result">PASS</output>') {
            $result = [regex]::Match($html, '<output id="result">([^<]+)</output>').Groups[1].Value
            throw "DOM fixture failed ($mode) $result"
        }
        Write-Output "DOM fixture passed ($mode)"
    }
} finally {
    $resolvedSandbox = (Resolve-Path -LiteralPath $sandbox).Path
    $resolvedTemp = (Resolve-Path -LiteralPath ([System.IO.Path]::GetTempPath())).Path.TrimEnd('\')
    if ($resolvedSandbox.StartsWith("$resolvedTemp\iotkiosk-dom-", [System.StringComparison]::OrdinalIgnoreCase)) {
        Remove-Item -LiteralPath $resolvedSandbox -Recurse -Force -ErrorAction SilentlyContinue
    }
}
