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
        <header id="promo">Promotion</header>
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
window.addEventListener("load", () => {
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
        const secret = document.createElement("input");
        secret.type = "password";
        secret.value = "private";
        document.body.appendChild(secret);
        const previous = messages.length;
        command({type: "config", bindings: [binding]});
        command({type: "select", selector: "#rooms"});
        command({type: "tree", selector: "#rooms"});
        check(messages.length === previous, "suppress DOM observations on auth form");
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
