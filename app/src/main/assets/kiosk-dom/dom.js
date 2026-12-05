(function () {
    "use strict";
    if (window !== window.top || location.protocol !== "https:" || window.__iotKioskDomInstalled) return;
    window.__iotKioskDomInstalled = true;
    const gecko = !window.IotKioskDom && typeof browser !== "undefined" && browser.runtime && browser.runtime.connectNative;
    if (gecko && location.port !== "") return;
    const transport = gecko ? browser.runtime.connectNative("iotKioskDom") : window.IotKioskDom;
    if (!transport) return;

    const actions = {
        hide: "display:none!important",
        collapse: "visibility:collapse!important;max-height:0!important;overflow:hidden!important",
        dim: "opacity:.25!important",
        blur: "filter:blur(8px)!important",
        noClick: "pointer-events:none!important"
    };
    const marker = "data-iot-kiosk-dom";
    const protectedSelector = "html,body,#root,[" + marker + "]";
    const excludeProtected = ":not(html):not(body):not(#root):not([" + marker + "])";
    const supportsIs = typeof CSS !== "undefined" && CSS.supports("selector(:is(body))");
    const secretFields = [
        "input[type=password]", "input[autocomplete~=current-password]", "input[autocomplete~=new-password]",
        "input[autocomplete~=one-time-code]", "input[name=otp i]", "input[name=totp i]", "input[name=pin i]"
    ].join(",");
    const formFields = "input,textarea,select,[contenteditable=true]";
    const styleProperties = new Set((
        "display position top right bottom left inset z-index visibility opacity " +
        "color background-color color-scheme font-family font-size " +
        "font-weight font-style line-height letter-spacing text-align text-decoration " +
        "text-transform white-space word-break overflow-wrap text-overflow " +
        "width height min-width max-width min-height max-height aspect-ratio box-sizing " +
        "margin margin-top margin-right margin-bottom margin-left padding padding-top " +
        "padding-right padding-bottom padding-left gap row-gap column-gap overflow " +
        "overflow-x overflow-y border border-width border-style border-color border-radius " +
        "outline outline-color outline-style outline-width box-shadow flex flex-direction " +
        "flex-wrap flex-grow flex-shrink flex-basis order align-items align-content align-self " +
        "justify-items justify-content justify-self grid grid-template-columns " +
        "grid-template-rows grid-auto-columns grid-auto-rows grid-auto-flow grid-column " +
        "grid-row place-items place-content object-fit object-position pointer-events"
    ).split(" "));
    const styleFunctions = new Set("rgb rgba hsl hsla calc min max clamp repeat minmax fit-content".split(" "));
    const loginSegments = /^(auth|accounts|login|passport|sso|oauth2?|signin|sign-in|otp|mfa|password|authorize|challenge)$/i;
    const removed = [];
    const missed = new Map();
    const stale = new Map();
    const allowedActions = Object.keys(actions).concat("remove");
    const report = (type, data) => {
        const payload = Object.assign({type}, data);
        const serialized = JSON.stringify(payload);
        if (serialized.length <= 24576) transport.postMessage(gecko ? payload : serialized);
    };

    let config = {};
    let selected = null;
    let picker = false;
    let style = null;
    let box = null;
    let blocked = new Set();
    let forceRules = false;
    let safetyCheckPending = false;
    let lastRules = "";
    let ruleCss = "";
    let lastRoute = "";
    let timer = 0;
    let bindingTimer = 0;
    let mutationFrame = 0;
    let paused = false;
    let saverIntervalMs = 0;
    let observer = null;
    let stylePreview = null;
    let blockedStyle = null;
    let lastCapability = null;
    let styleSource = null;
    let validatedStyle = "";

    function loginPage() {
        return loginSegments.test(location.hostname.split(".")[0]) ||
            location.pathname.split("/").some(part => {
                try { return loginSegments.test(decodeURIComponent(part)); } catch (_) { return true; }
            }) ||
            Boolean(document.querySelector(secretFields));
    }

    function styleOrigin() {
        return location.origin || new URL(location.href).origin;
    }

    function checkedStyle(source) {
        if (!supportsIs || typeof source !== "string" || source.length > 6000 ||
            /[@\\]/.test(source) || source.includes("/*") || source.includes("*/")) return "";
        let cursor = 0;
        const rules = [];
        while (source.slice(cursor).trim()) {
            const open = source.indexOf("{", cursor);
            const close = source.indexOf("}", open + 1);
            if (open <= cursor || close <= open || rules.length >= 40) return "";
            const selector = source.slice(cursor, open).trim();
            if (!selector || selector.length > 240 || /[{};|<]/.test(selector) || selector.includes("::")) return "";
            try { document.querySelector(selector); } catch (_) { return ""; }
            const declarations = source.slice(open + 1, close).split(";").map(value => value.trim()).filter(Boolean);
            if (!declarations.length || declarations.length > 32) return "";
            const declarationsCss = [];
            for (const declaration of declarations) {
                const colon = declaration.indexOf(":");
                if (colon < 1) return "";
                const property = declaration.slice(0, colon).trim().toLowerCase();
                const value = declaration.slice(colon + 1).trim();
                if (!styleProperties.has(property) || !value || value.length > 256 ||
                    !/^[a-z0-9 #.,%()+*/!_\t\r\n-]+$/i.test(value)) return "";
                let depth = 0;
                for (let index = 0; index < value.length; index++) {
                    if (value[index] === "(") {
                        const name = /([a-z-]+)\s*$/i.exec(value.slice(0, index));
                        if (!name || !styleFunctions.has(name[1].toLowerCase())) return "";
                        depth++;
                    }
                    if (value[index] === ")" && --depth < 0) return "";
                }
                if (depth !== 0) return "";
                const plainValue = value.replace(/\s*!\s*important\s*$/i, "").trim();
                if (plainValue.includes("!") || !CSS.supports(property, plainValue)) return "";
                declarationsCss.push(property + ":" + value);
            }
            rules.push(":is(" + selector + ")" + excludeProtected + "{" + declarationsCss.join(";") + "}");
            cursor = close + 1;
        }
        return rules.join("\n");
    }

    function pageStyle() {
        const saved = config.customStyles && config.customStyles[styleOrigin()];
        return stylePreview !== null ? stylePreview : saved && saved.enabled === true ? saved.css : "";
    }

    function writableStyle(authentication) {
        return supportsIs && !authentication && (!style || !style.isConnected || Boolean(style.sheet));
    }

    function reportStyleCapability(available) {
        if (lastCapability === available) return;
        lastCapability = available;
        report("styleCapability", {customCss: available});
    }

    function textOf(node, maximum) {
        if (!node || loginPage() || node.matches(secretFields) || node.querySelector(secretFields)) return "";
        return String(node && node.textContent || "").trim().replace(/\s+/g, " ").slice(0, maximum);
    }

    function query(selection, root = document, maximum = 80) {
        if (typeof selection !== "string" || selection.length === 0 || selection.length > 500) return [];
        try {
            return Array.prototype.slice.call(root.querySelectorAll(selection), 0, maximum);
        } catch (_) {
            return [];
        }
    }

    function scopeMatches(pattern) {
        if (typeof pattern !== "string" || !pattern.startsWith("https://") || pattern.length > 400) return false;
        const url = location.href.split("#")[0];
        if (pattern.endsWith("/*") && url.split("?")[0] === pattern.slice(0, -2)) return true;
        const parts = pattern.split("*");
        if (parts.length === 1) return pattern === url;
        const first = parts.shift();
        const last = parts.pop();
        if (!url.startsWith(first) || !url.endsWith(last)) return false;
        let next = first.length;
        const end = url.length - last.length;
        for (const part of parts) {
            const index = url.indexOf(part, next);
            if (index < 0 || index + part.length > end) return false;
            next = index + part.length;
        }
        return next <= end;
    }

    function undoRemovals() {
        for (const [node, place] of removed.splice(0).reverse()) {
            if (place.parentNode) place.parentNode.replaceChild(node, place);
        }
    }

    function cssRule(selector, action) {
        return (supportsIs ? ":is(" + selector + ")" : selector) + excludeProtected + "{" + actions[action] + "}";
    }

    function sampleVisible() {
        const count = 6;
        let hits = 0;
        for (let x = 0; x < count; x++) {
            for (let y = 0; y < count; y++) {
                const node = document.elementFromPoint(innerWidth * (x + .5) / count, innerHeight * (y + .5) / count);
                if (node && !node.matches(protectedSelector)) hits++;
            }
        }
        return hits;
    }

    function applyRules() {
        if (!document.documentElement || paused || saverIntervalMs || document.hidden) return;
        const authentication = loginPage();
        const styleAvailable = writableStyle(authentication);
        const active = config.enabled === false || authentication ? [] : (config.rules || []).slice(0, 100).filter(rule =>
            rule && rule.enabled !== false && allowedActions.includes(rule.action) && !blocked.has(rule.id) &&
            scopeMatches(rule.scope && rule.scope.urlPattern)
        );
        let structuralChange = forceRules || (authentication && removed.length > 0);
        forceRules = false;
        if (structuralChange) undoRemovals();
        if (authentication) {
            picker = false;
            selected = null;
            stylePreview = null;
            clearHighlight();
        }
        for (let index = removed.length - 1; index >= 0; index--) {
            const place = removed[index][1];
            if (!place.isConnected && !removed.some(([node]) => node.contains(place))) removed.splice(index, 1);
        }
        const removedCounts = new Map();
        for (const [, , id] of removed) removedCounts.set(id, (removedCounts.get(id) || 0) + 1);
        const sheet = [];
        const toRemove = [];
        const stat = [];
        for (const rule of active) {
            let count = 0;
            const alternatives = Array.isArray(rule.selectorAlternatives) ? rule.selectorAlternatives.slice(0, 8) : [];
            const selectors = [rule.selector].concat(alternatives);
            for (const selector of selectors) {
                if (typeof selector !== "string" || selector.length > 500) continue;
                let targets = query(selector).filter(node => !node.matches(protectedSelector));
                if (rule.mode === "jsText") {
                    const term = String(rule.text || "").slice(0, 200);
                    if (!term) continue;
                    targets = targets.filter(node => textOf(node, 300).includes(term));
                }
                if (rule.mode === "jsPredicate") break;
                if (!targets.length) {
                    if (document.readyState === "loading" && selector === rule.selector &&
                        rule.action !== "remove" && rule.mode !== "jsText" && !/[{};]/.test(selector) &&
                        (supportsIs || /^[a-z0-9_#.*>+~\s-]+$/i.test(selector))) {
                        sheet.push(cssRule(selector, rule.action));
                        safetyCheckPending = true;
                    }
                    continue;
                }
                count = targets.length;
                if (rule.action === "remove") {
                    for (const node of targets) toRemove.push([node, rule.id]);
                } else if (rule.mode === "jsText" || !supportsIs) {
                    for (const node of targets) {
                        const path = structuralSelector(node);
                        sheet.push(cssRule(path, rule.action));
                    }
                } else {
                    if (/[{};]/.test(selector)) break;
                    sheet.push(cssRule(selector, rule.action));
                }
                break;
            }
            count += removedCounts.get(rule.id) || 0;
            stat.push({id: rule.id, count, stale: count === 0});
        }

        const zoom = Math.max(30, Math.min(200, Number(config.zoom) || 100));
        if (zoom !== 100) sheet.push("html{zoom:" + zoom / 100 + "}");
        if (config.dark) sheet.push("html{color-scheme:dark}");
        if (config.showHidden) sheet.splice(0, sheet.length, ...sheet.map(css =>
            css.slice(0, css.indexOf("{")) + "{outline:2px dashed orange!important}"
        ));
        // The dashboard draws an animated header behind the rounded household surface.
        // Let that surface paint its own theme color right into the kiosk's top corners.
        if (!authentication && (styleOrigin() === "https://iot.yandex.ru" ||
            (styleOrigin() === "https://yandex.ru" && /^\/iot(?:\/|$)/.test(location.pathname)))) {
            sheet.push(".home-household-layout-iot__body{border-top-left-radius:0!important;border-top-right-radius:0!important}");
        }
        const custom = styleAvailable ? pageStyle() : "";
        if (custom && custom !== blockedStyle && config.enabled !== false) {
            if (custom !== styleSource) {
                styleSource = custom;
                validatedStyle = checkedStyle(custom);
                if (!validatedStyle) report("styleRejected", {});
            }
            if (validatedStyle) sheet.push(validatedStyle);
            if (!document.body && validatedStyle) safetyCheckPending = true;
        }
        if (!style || !style.isConnected) {
            style = document.createElement("style");
            style.setAttribute(marker, "rules");
            document.documentElement.appendChild(style);
            structuralChange = true;
        }
        reportStyleCapability(writableStyle(authentication));
        const css = sheet.join("\n");
        const checkDeferredSafety = safetyCheckPending && document.readyState !== "loading";
        if (css !== ruleCss || toRemove.length || structuralChange || checkDeferredSafety) {
            const previous = css !== ruleCss && !safetyCheckPending ? style.textContent : "";
            style.textContent = "";
            const before = document.body ? sampleVisible() : 0;
            style.textContent = css;
            if (!config.showHidden) {
                for (const [node, id] of toRemove) {
                    if (!node.isConnected || removed.length >= 100) continue;
                    const place = document.createComment("iot-kiosk");
                    node.parentNode.replaceChild(place, node);
                    removed.push([node, place, id]);
                }
            }
            if (before >= 5 && sampleVisible() / before < .2) {
                style.textContent = structuralChange ? "" : previous;
                undoRemovals();
                blocked = new Set(active.map(rule => rule.id));
                blockedStyle = custom || null;
                ruleCss = style.textContent;
                report("rollback", {reason: "visibleArea"});
                return;
            }
            if (checkDeferredSafety) safetyCheckPending = false;
            ruleCss = css;
        }

        const key = JSON.stringify(stat);
        if (key !== lastRules) {
            lastRules = key;
            if (stat.length) report("rules", {rules: stat});
        }
    }

    function queueRules() {
        if (mutationFrame || paused || saverIntervalMs || document.hidden) return;
        mutationFrame = requestAnimationFrame(() => {
            mutationFrame = 0;
            routeChanged();
            applyRules();
        });
    }

    function cssEscape(value) {
        return CSS.escape(value);
    }

    function stable(value) {
        if (!value || value.length > 80 || /^(css-|sc-|jss|_)[\w-]+|[a-f\d]{7,}|\d{4,}/i.test(value)) return false;
        return !(config.unstableClasses || []).slice(0, 10).some(pattern =>
            typeof pattern === "string" && pattern.length < 60 && value.includes(pattern)
        );
    }

    function structuralSelector(node) {
        const segments = [];
        let current = node;
        while (current && current !== document.documentElement && segments.length < 12) {
            if (stable(current.id) && query("#" + cssEscape(current.id), document, 2).length === 1) {
                segments.unshift("#" + cssEscape(current.id));
                break;
            }
            let index = 1;
            for (let sibling = current.previousElementSibling; sibling; sibling = sibling.previousElementSibling) {
                if (sibling.localName === current.localName) index++;
            }
            segments.unshift(cssEscape(current.localName) + ":nth-of-type(" + index + ")");
            current = current.parentElement;
        }
        return segments.join(" > ");
    }

    function selectors(node) {
        const tag = cssEscape(node.localName);
        const values = [];
        if (stable(node.id)) values.push(["#" + cssEscape(node.id), 100]);
        for (const key of ["data-testid", "data-id", "aria-label", "role"]) {
            const value = node.getAttribute(key);
            if (stable(value)) values.push([tag + "[" + key + "=" + cssEscape(value) + "]", 90]);
        }
        const classes = Array.from(node.classList).filter(stable).slice(0, 4);
        if (classes.length) values.push([tag + "." + classes.map(cssEscape).join("."), 70]);
        values.push([structuralSelector(node), 50]);
        return values.map(([selector, score]) => {
            const count = query(selector).length;
            return {selector, score: score - Math.max(0, count - 1), count};
        }).filter(item => item.count).sort((a, b) => b.score - a.score);
    }

    function describe(node, includeText = false) {
        const r = node.getBoundingClientRect();
        const computed = getComputedStyle(node);
        return {
            tag: node.localName,
            selector: structuralSelector(node),
            text: includeText ? textOf(node, 100) : "",
            children: node.childElementCount,
            width: Math.round(r.width),
            height: Math.round(r.height),
            display: computed.display,
            position: computed.position
        };
    }

    function clearHighlight() {
        if (box) box.remove();
        box = null;
    }

    function highlight(nodes) {
        clearHighlight();
        if (!document.documentElement || nodes.length === 0) return;
        box = document.createElement("div");
        box.setAttribute(marker, "highlight");
        box.style.cssText = "position:fixed;top:0;right:0;bottom:0;left:0;pointer-events:none;z-index:2147483647";
        for (const node of nodes.slice(0, 20)) {
            const rect = node.getBoundingClientRect();
            const outline = document.createElement("div");
            outline.style.cssText = "position:absolute;box-sizing:border-box;border:2px solid #00c3ff;left:" +
                rect.left + "px;top:" + rect.top + "px;width:" + rect.width + "px;height:" + rect.height + "px";
            if (nodes.length === 1) {
                const label = document.createElement("span");
                label.style.cssText = "background:#006b91;color:white;font:12px sans-serif;white-space:nowrap";
                label.textContent = node.localName + " " + Math.round(rect.width) + "×" + Math.round(rect.height);
                outline.appendChild(label);
            }
            box.appendChild(outline);
        }
        document.documentElement.appendChild(box);
    }

    function choose(node) {
        if (loginPage() || !(node instanceof Element) || node.matches(protectedSelector) || node.closest(formFields)) return;
        selected = node;
        highlight([node]);
        const ancestors = [];
        for (let parent = node.parentElement; parent && ancestors.length < 12; parent = parent.parentElement) {
            ancestors.push(describe(parent));
        }
        const cards = Array.from(node.children).slice(0, 12);
        const firstCard = cards[0];
        let bindingSuggestion = null;
        if (firstCard && cards.filter(card => card.localName === firstCard.localName).length >= 2) {
            const fields = Array.from(firstCard.children).slice(0, 10);
            const value = fields.find(field => /\d\s*(?:°|℃|℉|%|мм\s*рт|mmHg|hPa|гПа|ppm|лк|lx)/i.test(textOf(field, 80)))
                || fields.find(field => /^[+\-−]?\d+(?:[.,]\d+)?$/.test(textOf(field, 80)));
            const label = fields.find(field => field !== value && textOf(field, 80));
            if (label && value) {
                const childSelector = field => {
                    const siblings = fields.filter(sibling => sibling.localName === field.localName);
                    return ":scope > " + cssEscape(field.localName) + ":nth-of-type(" + (siblings.indexOf(field) + 1) + ")";
                };
                bindingSuggestion = {
                    container: (selectors(node).find(candidate => candidate.count === 1) ||
                        {selector: structuralSelector(node)}).selector,
                    item: ":scope > " + cssEscape(firstCard.localName),
                    label: childSelector(label), value: childSelector(value)
                };
            }
        }
        report("selection", {node: describe(node, true), ancestors, selectors: selectors(node), bindingSuggestion});
    }

    function pick(event) {
        if (!picker || loginPage() || !(event.target instanceof Element)) return;
        event.preventDefault();
        event.stopImmediatePropagation();
        if (event.type === "pointerdown" || event.detail === 0) choose(event.target);
    }

    const recoveredRooms = new Map();
    const roomMetric = /[+−-]?\d+(?:[.,]\d+)?\s*(?:°(?:\s*[CСF])?|℃|℉|%|мм\s*рт\.?\s*ст\.?|mmHg|hPa|ppm|лк)/gi;

    function roomReadings(container, maximum) {
        if (!container || !container.isConnected || container.children.length < 2 ||
            container.children.length > 40) return [];
        const rows = [];
        for (const child of container.children) {
            if (child.children.length < 2 || child.children.length > 8) continue;
            const label = textOf(child.firstElementChild, 80);
            const raw = Array.from(child.children).slice(1).map(node => textOf(node, 120)).join(" ").trim();
            if (!label || !raw || label.length > 64 || raw.replace(roomMetric, "").replace(/[\s·|,;/]+/g, "")) continue;
            rows.push({label, value: raw, unit: "", ts: Math.floor(Date.now() / 1000)});
        }
        return rows.length >= 2 && new Set(rows.map(row => row.label)).size === rows.length
            ? rows.slice(0, maximum) : [];
    }

    // Older pickers stored only a path of sibling indices. Recover an unambiguous room table
    // on the same dashboard after Yandex inserts, removes or moves a wrapper.
    function recoverRoomBinding(binding, maximum, now) {
        const url = new URL(location.href);
        if (!document.body || typeof binding.container !== "string" ||
            !(url.origin === "https://yandex.ru" && /^\/iot(?:\/|$)/.test(url.pathname)) ||
            !binding.container.includes(":nth-of-type(") || binding.item !== ":scope > div") return [];
        const previous = recoveredRooms.get(binding.id);
        if (previous && previous.route === url.pathname) {
            const rows = roomReadings(previous.node, maximum);
            if (rows.length || now < previous.retryAt) return rows;
        }
        const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
        const visited = new Set();
        let best = null, bestRows = [], tied = false;
        for (let count = 0, text; count < 3000 && (text = walker.nextNode()); count++) {
            if (!/[°℃℉%]/.test(text.nodeValue) || !text.parentElement ||
                text.parentElement.closest("script,style,textarea,input,form,[contenteditable=true]")) continue;
            let node = text.parentElement;
            for (let depth = 0; node && depth < 8; depth++, node = node.parentElement) {
                if (visited.has(node)) continue;
                visited.add(node);
                const rows = roomReadings(node, maximum);
                if (rows.length > bestRows.length) {
                    best = node;
                    bestRows = rows;
                    tied = false;
                } else if (rows.length && rows.length === bestRows.length) {
                    tied = true;
                }
            }
        }
        if (recoveredRooms.size >= 20) recoveredRooms.clear();
        recoveredRooms.set(binding.id, {node: tied ? null : best, route: url.pathname, retryAt: now + 10000});
        return tied ? [] : bestRows;
    }

    function updateBindings(nativeSample = false) {
        clearTimeout(bindingTimer);
        if (paused || (!saverIntervalMs && document.hidden)) return;
        const configured = (config.bindings || []).slice(0, 20).filter(binding =>
            binding && binding.enabled !== false
        );
        if (!configured.length) return;
        if (saverIntervalMs && navigator.onLine === false) return;
        if (loginPage()) {
            if (saverIntervalMs) {
                if (style && ruleCss) {
                    style.textContent = "";
                    ruleCss = "";
                }
                undoRemovals();
            }
            return;
        }
        const bindings = configured.filter(binding => scopeMatches(binding.urlPattern));
        if (!bindings.length && !saverIntervalMs) return;
        const now = Date.now();
        let next = saverIntervalMs || 3600000;
        const batch = [];
        for (const binding of bindings) {
            const interval = saverIntervalMs ||
                Math.max(10, Math.min(3600, Number(binding.refreshSec) || 60)) * 1000;
            const due = missed.get(binding.id) || 0;
            if (!nativeSample && now < due) {
                next = Math.min(next, due - now);
                continue;
            }
            next = Math.min(next, interval);
            missed.set(binding.id, now + interval);
            const container = query(binding.container, document, 1)[0];
            const maximum = Math.max(1, Math.min(20, Number(binding.maxItems) || 12));
            const items = container ? query(binding.item, container, maximum) : [];
            const values = [];
            for (const item of items) {
                const label = textOf(query(binding.label, item, 1)[0], 80);
                const raw = textOf(query(binding.value, item, 1)[0], 80);
                if (!label || !raw) continue;
                // Preserve composite readings. The panel formats each measurement in the group.
                const number = raw.match(/^[+\-−]?\d+(?:[.,]\d+)?(?=[^\d]*$)/);
                values.push({label, value: number ? number[0].replace(",", ".") : raw,
                    unit: number ? raw.slice(number.index + number[0].length).trim() : "", ts: Math.floor(now / 1000)});
            }
            if (!values.length) values.push(...recoverRoomBinding(binding, maximum, now));
            const failures = values.length ? 0 : (stale.get(binding.id) || 0) + 1;
            stale.set(binding.id, failures);
            if (values.length || failures === 3) batch.push({id: binding.id, values, stale: failures >= 3});
        }
        if (batch.length) report("bindings", {bindings: batch});
        if (!saverIntervalMs) bindingTimer = setTimeout(updateBindings, next);
    }

    function routeChanged() {
        if (lastRoute === location.href) return;
        lastRoute = location.href;
        stylePreview = null;
        blockedStyle = null;
        blocked.clear();
        missed.clear();
        stale.clear();
        forceRules = true;
        queueRules();
        updateBindings();
    }

    function startObserver() {
        if (observer || !document.documentElement || paused || saverIntervalMs || document.hidden) return;
        if (!(config.rules || []).length && !(config.bindings || []).length && !pageStyle()) return;
        observer = new MutationObserver(records => {
            if (records.some(record => {
                const element = record.target.nodeType === 1 ? record.target : record.target.parentElement;
                if (element && element.closest("[" + marker + "]")) return false;
                const nodes = Array.from(record.addedNodes).concat(Array.from(record.removedNodes));
                return !nodes.length || nodes.some(node => node.nodeType === 1 && !node.hasAttribute(marker));
            })) queueRules();
        });
        observer.observe(document.documentElement, {subtree: true, childList: true, attributes: true, characterData: true});
    }

    function stopObserver() {
        if (observer) observer.disconnect();
        observer = null;
    }

    function setVisibility(data) {
        const nextPaused = data.visible === false;
        const interval = data.saverIntervalSec;
        const nextSaver = !nextPaused && Number.isInteger(interval)
            ? Math.max(10, Math.min(300, interval)) * 1000 : 0;
        if (paused === nextPaused && saverIntervalMs === nextSaver) return false;
        paused = nextPaused;
        saverIntervalMs = nextSaver;
        missed.clear();
        if (paused || saverIntervalMs) {
            picker = false;
            selected = null;
            clearHighlight();
            stopObserver();
            if (mutationFrame) cancelAnimationFrame(mutationFrame);
            mutationFrame = 0;
        }
        return true;
    }

    // Page scale below 100 % lays the page out as if the screen were wider and draws it smaller.
    // "width=device-width" with a smaller initial-scale extends the layout width to fill the
    // screen, so full-height layouts keep filling it. The page's own viewport is kept aside and
    // restored when the scale returns to 100 %.
    const viewportOriginal = "data-iot-kiosk-viewport";
    let viewportContent = "";
    let viewportObserver = null;

    function viewportMetas() {
        return Array.from(document.getElementsByTagName("meta"))
            .filter(meta => (meta.getAttribute("name") || "").toLowerCase() === "viewport");
    }

    function applyViewport() {
        const root = document.documentElement;
        if (!root) return;
        const scale = Math.max(30, Math.min(100, Number(config.pageScale) || 100)) / 100;
        const next = scale === 1 ? "" :
            "width=device-width,initial-scale=" + scale + ",minimum-scale=" + scale +
            ",maximum-scale=" + scale + ",user-scalable=no";
        if (!next && !viewportContent) return;
        viewportContent = next;
        let own = null;
        let pageMeta = false;
        for (const meta of viewportMetas()) {
            if (meta.getAttribute(marker) === "viewport") {
                own = meta;
                continue;
            }
            pageMeta = true;
            if (next) {
                if (!meta.hasAttribute(viewportOriginal)) {
                    meta.setAttribute(viewportOriginal, meta.getAttribute("content") || "");
                }
                if (meta.getAttribute("content") !== next) meta.setAttribute("content", next);
            } else if (meta.hasAttribute(viewportOriginal)) {
                meta.setAttribute("content", meta.getAttribute(viewportOriginal));
                meta.removeAttribute(viewportOriginal);
            }
        }
        if (next && !pageMeta && !own) {
            own = document.createElement("meta");
            own.setAttribute(marker, "viewport");
            own.setAttribute("name", "viewport");
            (document.head || root).appendChild(own);
        }
        if (own) {
            if (next) own.setAttribute("content", next);
            else own.remove();
        }
        watchViewport(Boolean(next));
    }

    function watchViewport(enabled) {
        if (viewportObserver) viewportObserver.disconnect();
        viewportObserver = null;
        if (!enabled || typeof MutationObserver === "undefined") return;
        // Only the head and the page's viewport tags are observed: cheap on busy pages.
        viewportObserver = new MutationObserver(records => {
            const touched = records.some(record => record.type === "attributes" ?
                record.target.getAttribute("content") !== viewportContent :
                Array.from(record.addedNodes).some(node => node.nodeName === "HEAD" ||
                    (node.nodeName === "META" && node.getAttribute(marker) !== "viewport")));
            if (touched) applyViewport();
        });
        viewportObserver.observe(document.documentElement, {childList: true});
        if (document.head) viewportObserver.observe(document.head, {childList: true});
        for (const meta of viewportMetas()) {
            if (meta.getAttribute(marker) !== "viewport") {
                viewportObserver.observe(meta, {attributes: true, attributeFilter: ["content"]});
            }
        }
    }

    function command(data) {
        if (!data || typeof data !== "object") return;
        if (data.type === "sampleSensors") {
            if (saverIntervalMs && !paused) updateBindings(true);
            return;
        }
        if (saverIntervalMs && data.type !== "config" && data.type !== "visibility") return;
        if (loginPage() && data.type !== "config" && data.type !== "visibility") return;
        switch (data.type) {
            case "config":
                config = Object.assign({}, data, {
                    rules: Array.isArray(data.rules) ? data.rules : [],
                    bindings: Array.isArray(data.bindings) ? data.bindings : [],
                    unstableClasses: Array.isArray(data.unstableClasses) ? data.unstableClasses : []
                });
                setVisibility(data);
                applyViewport();
                stylePreview = null;
                blockedStyle = null;
                blocked.clear();
                missed.clear();
                stale.clear();
                forceRules = true;
                stopObserver();
                applyRules();
                startObserver();
                updateBindings();
                break;
            case "cssPreview":
                if (data.origin !== styleOrigin() || typeof data.css !== "string") return;
                if (data.css.trim() && !checkedStyle(data.css)) {
                    report("styleRejected", {});
                    return;
                }
                stylePreview = data.css;
                blockedStyle = null;
                applyRules();
                startObserver();
                break;
            case "cssCancel":
                stylePreview = null;
                blockedStyle = null;
                applyRules();
                break;
            case "visibility":
                if (!setVisibility(data)) break;
                queueRules();
                startObserver();
                updateBindings();
                break;
            case "picker":
                picker = data.enabled === true;
                if (!picker) clearHighlight();
                break;
            case "select":
                choose(query(data.selector, document, 1)[0]);
                break;
            case "parent":
                if (selected) choose(selected.parentElement);
                break;
            case "child":
                if (selected) choose(selected.firstElementChild);
                break;
            case "highlight":
                highlight(query(data.selector));
                break;
            case "tree": {
                const root = query(data.selector, document, 1)[0] || document.body;
                const term = typeof data.text === "string" ? data.text.toLowerCase().slice(0, 60) : "";
                const matches = term ? query("*", root, 400).filter(node => textOf(node, 160).toLowerCase().includes(term)) :
                    (root ? Array.from(root.children) : []);
                const visibleNodes = matches.filter(node => !node.closest(formFields));
                report("tree", {count: visibleNodes.length, nodes: visibleNodes.slice(0, 40).map(node => describe(node, true))});
                break;
            }
        }
    }

    if (gecko) {
        transport.onMessage.addListener(command);
    } else {
        transport.onmessage = event => {
            try { command(JSON.parse(event.data)); } catch (_) { /* Invalid messages are ignored. */ }
        };
        if (window.__kioskInitialConfig) {
            command(window.__kioskInitialConfig);
            delete window.__kioskInitialConfig;
        }
    }

    document.addEventListener("pointerdown", pick, true);
    document.addEventListener("click", pick, true);
    document.addEventListener("visibilitychange", () => {
        if (saverIntervalMs) return;
        if (document.hidden) {
            clearTimeout(bindingTimer);
            stopObserver();
        } else {
            queueRules();
            startObserver();
            updateBindings();
        }
    });
    document.addEventListener("DOMContentLoaded", () => {
        applyViewport();
        applyRules();
        startObserver();
        updateBindings();
    }, {once: true});
    window.addEventListener("popstate", routeChanged);
    window.addEventListener("hashchange", routeChanged);
    for (const method of ["pushState", "replaceState"]) {
        const original = history[method];
        history[method] = function () {
            const result = original.apply(this, arguments);
            routeChanged();
            return result;
        };
    }
    // Gecko's isolated script cannot patch the page's History object.
    if (gecko) {
        for (const event of ["pointerup", "focus", "load"]) {
            window.addEventListener(event, () => {
                clearTimeout(timer);
                timer = setTimeout(routeChanged, 100);
            }, true);
        }
    }
    routeChanged();
    report("ready", {customCss: writableStyle(loginPage())});
})();
