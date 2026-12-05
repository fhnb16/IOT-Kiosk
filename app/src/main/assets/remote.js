"use strict";

const words = {
  control: ["Управление панелью", "Panel control"], connectHelp: ["Введите код, показанный в настройках панели", "Enter the code shown in your panel settings"],
  code: ["Шестизначный PIN", "Six-digit PIN"], connect: ["Подключиться", "Connect"], disconnected: ["Не подключено", "Disconnected"],
  pin_format: ["Введите шесть цифр PIN", "Enter all six PIN digits"],
  online: ["Подключено", "Connected"], panel: ["Киоск", "Kiosk"], kiosk: ["Киоск", "Kiosk"], screen: ["Экран", "Display"],
  rules: ["Правила страницы", "Page rules"], profile: ["Профиль панели", "Panel profile"], schedule: ["Расписание и пробуждение", "Schedule and wake"],
  layout: ["Раскладка заставки", "Screensaver layout"], bindings: ["DOM-привязки", "DOM bindings"], addRule: ["Добавить правило", "Add rule"],
  addBinding: ["Добавить привязку", "Add binding"], assistant: ["Ассистент", "Assistant"], weather: ["Погода", "Weather"],
  export: ["Экспорт JSON", "Export JSON"], import: ["Импорт JSON", "Import JSON"], disconnect: ["Отключиться", "Disconnect"],
  refresh: ["Обновить профиль", "Refresh profile"], save: ["Применить к панели", "Apply to panel"], saved: ["Настройки сохранены", "Settings saved"],
  draft: ["Изменения готовы к применению", "Changes ready to apply"], importReady: ["Профиль загружен для проверки и применения", "Profile loaded for review"],
  confirmDiscard: ["Сбросить правки в браузере?", "Discard edits in this browser?"], noItems: ["Пока ничего не добавлено", "Nothing added yet"],
  reload: ["Перезагрузить страницу", "Reload page"], saver: ["Включить заставку", "Show screensaver"], wake: ["Разбудить экран", "Wake screen"],
  done: ["Команда выполнена", "Command completed"], remove: ["Удалить", "Remove"], standby: ["Заставка после простоя, мин", "Screensaver idle time, min"],
  url: ["Стартовый HTTPS-адрес", "Start HTTPS address"], tabs: ["Вкладки, по одному HTTPS-адресу в строке", "Tabs, one HTTPS address per line"],
  zoom: ["Размер текста страницы, %", "Page text size, %"], pageScale: ["Масштаб страницы, %", "Page scale, %"],
  siteVersion: ["Версия сайта", "Site version"], uaPhone: ["Телефон", "Phone"], uaTablet: ["Планшет", "Tablet"],
  uaDesktop: ["Компьютер", "Desktop"], uaCustom: ["Свой User-Agent", "Custom User-Agent"], brightness: ["Яркость, %", "Brightness, %"], orient: ["Ориентация", "Orientation"],
  scale: ["Масштаб шрифта, %", "Font scale, %"], lang: ["Язык", "Language"], theme: ["Тема", "Theme"],
  dark: ["Тёмная", "Dark"], light: ["Светлая", "Light"], system: ["Системная", "System"], amoled: ["AMOLED", "AMOLED"],
  accent: ["Акцентный цвет", "Accent color"], panel: ["Мятный", "Mint"],
  customAccent: ["Свой цвет", "Custom color"], sensorPeriod: ["Опрос датчиков, с", "Sensor refresh, s"],
  auto: ["Авто", "Auto"], portrait: ["Портретная", "Portrait"], landscape: ["Альбомная", "Landscape"],
  gestures: ["Жесты", "Gestures"], immersive: ["Полноэкранный режим", "Fullscreen"], pill: ["Полоска навигации", "Navigation pill"],
  drop: ["Плавающая кнопка", "Floating button"], edges: ["Краевые жесты", "Edge gestures"], dropSize: ["Размер кнопки, dp", "Floating button size, dp"],
  dropRight: ["Кнопка справа", "Floating button on the right"], dropY: ["Позиция кнопки, %", "Floating button position, %"],
  idleBlack: ["Чёрный экран при простое", "Black screen on idle"], shift: ["Сдвиг элементов заставки", "Shift screensaver elements"],
  hour24: ["24-часовой формат", "24-hour clock"], caption: ["Подпись", "Caption"], slideSec: ["Интервал слайдов, с", "Slideshow interval, s"],
  night: ["Ночное расписание", "Night schedule"], start: ["Начало", "Starts"], end: ["Окончание", "Ends"], days: ["Дни недели", "Days of week"],
  lightWake: ["Пробуждение по освещению", "Wake on light"], proximityWake: ["Пробуждение по приближению", "Wake on proximity"],
  lightLux: ["Порог освещения, лк", "Light threshold, lx"], wakeSeconds: ["Время пробуждения, с", "Wake duration, s"],
  clock: ["Часы", "Clock"], date: ["Дата", "Date"], rooms: ["Комнаты", "Room readings"], visible: ["Показывать", "Visible"],
  size: ["Размер, sp", "Size, sp"], opacity: ["Непрозрачность, %", "Opacity, %"], layer: ["Слой", "Layer"],
  x: ["По горизонтали, %", "Horizontal position, %"], y: ["По вертикали, %", "Vertical position, %"], color: ["Цвет", "Color"],
  enabled: ["Включено", "Enabled"], rulesEnabled: ["Применять правила", "Apply rules"], showHidden: ["Обводить цели правил", "Outline rule targets"],
  target: ["CSS-селектор", "CSS selector"], scope: ["Область HTTPS URL, * для шаблона", "HTTPS URL pattern, * as wildcard"],
  alternatives: ["Запасные селекторы, по одному в строке", "Fallback selectors, one per line"], action: ["Действие", "Action"],
  hide: ["Скрыть", "Hide"], collapse: ["Свернуть", "Collapse"], dim: ["Приглушить", "Dim"], blur: ["Размыть", "Blur"], noClick: ["Отключить нажатия", "Disable clicks"],
  criteria: ["Условие", "Condition"], css: ["Селектор", "Selector"], jsText: ["Селектор и текст", "Selector and text"], terms: ["Текст для совпадения", "Matching text"],
  name: ["Название", "Name"], container: ["Селектор контейнера", "Container selector"], item: ["Селектор карточки", "Item selector"],
  label: ["Селектор подписи", "Label selector"], value: ["Селектор значения", "Value selector"], interval: ["Интервал обновления, с", "Refresh interval, s"],
  maximum: ["Лимит карточек", "Item limit"], assistMode: ["Режим", "Mode"], modal: ["Модальное окно", "Modal"], full: ["Полноэкранная страница", "Fullscreen page"],
  app: ["Приложение", "App"], assistApp: ["Компонент приложения", "App component"], assistHeight: ["Высота окна, %", "Modal height, %"],
  assistTimeout: ["Автозакрытие, с", "Auto-close, s"], assistLock: ["Открывать на экране блокировки", "Open on the lock screen"], source: ["Источник", "Source"], city: ["Город", "City"], latitude: ["Широта", "Latitude"], longitude: ["Долгота", "Longitude"],
  invalid_profile: ["Проверьте значения полей профиля", "Check the profile fields"], invalid_json: ["Файл не содержит корректный JSON", "The file does not contain valid JSON"],
  invalid_code: ["Код доступа неверен", "Invalid access code"], try_later: ["Слишком много попыток. Повторите позже", "Too many attempts. Try again later"],
  profile_changed: ["Профиль изменился на панели. Экспортируйте правки перед обновлением", "Profile changed on the panel. Export your edits before refreshing"],
  panel_unavailable: ["Откройте настройки LAN на панели", "Open LAN settings on the panel"], session_closed: ["Сессия на панели завершилась", "The panel session ended"],
  action_unavailable: ["Команда сейчас недоступна на панели", "The panel cannot run this command now"], panel_busy: ["Панель занята", "The panel is busy"],
  profile_too_large: ["Профиль слишком большой", "Profile is too large"], origin_mismatch: ["Адрес сервера не совпадает с текущей страницей", "Server address does not match this page"],
  server_error: ["Ошибка панели при обработке запроса", "The panel could not process the request"]
};

const el = id => document.getElementById(id);
Object.assign(words, {
  previewPage: ["Снимок страницы", "Page snapshot"], hidePreview: ["Скрыть снимок", "Hide snapshot"],
  preview_unavailable: ["Разбудите панель, откройте веб-страницу и дождитесь её загрузки.", "Wake the panel, open the web page and let it finish loading."],
  preview_rate: ["Следующий снимок доступен через две секунды.", "Wait two seconds before requesting another snapshot."],
  blackScreen: ["Затемнить экран", "Dim to black"], mediaVolume: ["Громкость медиа", "Media volume"],
  applyVolume: ["Установить громкость", "Set volume"], invalid_level: ["Уровень громкости недоступен", "Volume level unavailable"],
  brightnessPlan: ["Яркость по времени", "Scheduled brightness"], day: ["День", "Day"],
  evening: ["Вечер", "Evening"], nightLight: ["Ночь", "Night"],
  shiftContent: ["Сдвиг веб-панели", "Shift web panel content"], yandexWeather: ["Яндекс Погода", "Yandex Weather"],
  action_rate: ["Подождите секунду перед следующей командой", "Wait a second before the next command"]
});
let language = navigator.language.toLowerCase().startsWith("ru") ? "ru" : "en";
const t = key => words[key]?.[language === "en" ? 1 : 0] ?? key;
let token = "";
let revision = "";
let profile = null;
let dirty = false;
let busy = false;
const tabTokenKey = "iot-kiosk-lan-token";

function rememberToken(value) {
  token = value;
  try {
    if (value) sessionStorage.setItem(tabTokenKey, value);
    else sessionStorage.removeItem(tabTokenKey);
  } catch (_) {
    // The session still works in this page when tab storage is unavailable.
  }
}

function translate() {
  document.documentElement.lang = language;
  for (const node of document.querySelectorAll("[data-i18n]")) node.textContent = t(node.dataset.i18n);
}
function report(key, error = false) {
  const box = el(profile ? "message" : "connectMessage");
  box.textContent = t(key);
  box.dataset.error = String(error);
}
function connection(online) {
  if (!online) clearPreview();
  el("connection").textContent = t(online ? "online" : "disconnected");
  el("connection").classList.toggle("online", online);
}
function setBusy(next) {
  busy = next;
  for (const control of document.querySelectorAll("button,input,textarea,select")) control.disabled = next;
}
function changed() {
  if (!dirty) report("draft");
  dirty = true;
}

function readValue(field, kind) {
  if (kind === "check") return field.checked;
  if (kind === "number") return field.valueAsNumber;
  if (kind === "fraction") return field.valueAsNumber / 100;
  if (kind === "lines") return field.value.split("\n").map(line => line.trim()).filter(Boolean);
  return field.value.trim();
}

function field(parent, object, key, label, options = {}) {
  const {kind = "text", values, min, max, step = 1, wide = false, initial, required = false} = options;
  const wrapper = document.createElement("label");
  wrapper.className = "field" + (kind === "check" ? " check" : "") + (wide ? " wide" : "");
  const title = document.createElement("span");
  title.textContent = t(label);
  const control = document.createElement(values ? "select" : kind === "lines" ? "textarea" : "input");
  if (values) {
    for (const value of values) {
      const [id, name] = Array.isArray(value) ? value : [value, value];
      const option = document.createElement("option");
      option.value = id;
      option.textContent = t(name);
      control.append(option);
    }
  } else if (kind === "lines") {
    control.rows = 3;
  } else {
    control.type = kind === "check" ? "checkbox" : kind === "fraction" ? "number" : kind;
  }
  if (min !== undefined) control.min = min;
  if (max !== undefined) control.max = max;
  if (kind === "number" || kind === "fraction") control.step = step;
  control.required = required;
  if (kind === "text" || kind === "url" || kind === "lines") {
    control.maxLength = max ?? 2048;
    control.spellcheck = false;
  }
  const value = object[key] ?? initial;
  if (kind === "check") {
    control.checked = Boolean(value);
    wrapper.append(control, title);
  } else {
    control.value = kind === "lines" ? (Array.isArray(value) ? value.join("\n") : "") :
      kind === "fraction" ? (value == null ? "" : Math.round(value * 100)) : value ?? "";
    wrapper.append(title, control);
  }
  control.addEventListener("input", () => {
    const next = readValue(control, kind);
    if (typeof next === "number" && Number.isNaN(next)) delete object[key];
    else if (next === "" && !required && initial === undefined) delete object[key];
    else object[key] = next;
    changed();
  });
  parent.append(wrapper);
}

const checkbox = (parent, object, key, label, initial = false) => field(parent, object, key, label, {kind:"check", initial});
const number = (parent, object, key, label, min, max, initial, step = 1) =>
  field(parent, object, key, label, {kind:"number", min, max, initial, step});
const select = (parent, object, key, label, values, initial) => field(parent, object, key, label, {values, initial});
const fraction = (parent, object, key, label, initial) => field(parent, object, key, label, {kind:"fraction", min:0, max:100, initial});

function renderFields() {
  const {kiosk, screen, gestures, theme, display, dom} = profile;
  for (const id of ["kioskFields","screenFields","scheduleFields","layoutFields","rulesFields","settingsFields","assistantFields","weatherFields"]) el(id).replaceChildren();

  const web = el("kioskFields");
  field(web, kiosk, "url", "url", {kind:"url", wide:true, required:true});
  field(web, kiosk, "tabs", "tabs", {kind:"lines", wide:true, max:33000});
  number(web, kiosk, "pageScale", "pageScale", 30, 100, 100, 5);
  number(web, kiosk, "textZoom", "zoom", 30, 200, 100);
  const agents = [["android","uaPhone"],["tablet","uaTablet"],["desktop","uaDesktop"]];
  if (kiosk.ua === "custom" || kiosk.customUa) agents.push(["custom","uaCustom"]);
  select(web, kiosk, "ua", "siteVersion", agents, "android");
  checkbox(web, gestures, "immersive", "immersive", true);

  const mainScreen = el("screenFields");
  number(mainScreen, screen, "brightness", "brightness", 1, 100, 70);
  select(mainScreen, screen, "orientation", "orient", ["auto","portrait","landscape"], "auto");
  number(mainScreen, display, "idle", "standby", 0, 240, 5);
  checkbox(mainScreen, display, "idleBlack", "idleBlack");
  checkbox(mainScreen, display, "shift", "shift", true);
  checkbox(mainScreen, display, "shiftContent", "shiftContent");
  checkbox(mainScreen, display, "hour24", "hour24", true);
  field(mainScreen, display, "caption", "caption", {max:100, initial:""});
  number(mainScreen, display, "slideSec", "slideSec", 10, 3600, 30);

  const schedule = el("scheduleFields");
  checkbox(schedule, display, "night", "night");
  field(schedule, display, "start", "start", {kind:"time", initial:"23:00"});
  field(schedule, display, "end", "end", {kind:"time", initial:"07:00"});
  const days = new Intl.DateTimeFormat(language, {weekday:"short", timeZone:"UTC"});
  const group = document.createElement("div");
  group.className = "field wide";
  const label = document.createElement("span");
  label.textContent = t("days");
  const toggles = document.createElement("div");
  toggles.className = "actions";
  group.append(label, toggles);
  for (let bit = 0; bit < 7; bit++) {
    const flag = 1 << bit;
    const day = {[bit]: Boolean((display.days ?? 127) & flag)};
    checkbox(toggles, day, bit, days.format(new Date(Date.UTC(2024, 0, bit + 1))));
    toggles.lastElementChild.addEventListener("input", () => {
      display.days = day[bit] ? (display.days ?? 127) | flag : (display.days ?? 127) & ~flag;
    });
  }
  schedule.append(group);
  checkbox(schedule, display, "lightWake", "lightWake");
  checkbox(schedule, display, "proximityWake", "proximityWake");
  number(schedule, display, "lightLux", "lightLux", 2, 10000, 50);
  number(schedule, display, "wakeSeconds", "wakeSeconds", 5, 600, 30);
  checkbox(schedule, display, "brightnessPlan", "brightnessPlan");
  for (const [phase, time, percent] of [["day","07:00",75],["evening","18:00",45],["nightLight","22:00",15]]) {
    field(schedule, display, phase + "At", phase, {kind:"time", initial:time});
    number(schedule, display, phase + "Pct", "brightness", 1, 100, percent);
  }

  const layout = el("layoutFields");
  fraction(layout, display, "saverX", "x", 0.5);
  fraction(layout, display, "saverY", "y", 0.5);
  for (const [index, block] of ["clock","date","caption","weather","rooms"].entries()) {
    const section = document.createElement("details");
    section.className = "group";
    const title = document.createElement("summary");
    title.textContent = t(block);
    const grid = document.createElement("div");
    grid.className = "grid";
    const key = name => "block_" + block + "_" + name;
    checkbox(grid, display, key("visible"), "visible", true);
    number(grid, display, key("size"), "size", 12, 96, index === 0 ? 56 : 16);
    field(grid, display, key("color"), "color", {kind:"color", initial:index === 0 ? "#F3F5F4" : "#C7CDCA"});
    number(grid, display, key("opacity"), "opacity", 25, 100, 100);
    number(grid, display, key("layer"), "layer", 0, 4, index);
    fraction(grid, display, key("x"), "x", display.saverX ?? 0.5);
    fraction(grid, display, key("y"), "y", display.saverY ?? 0.5);
    section.append(title, grid);
    layout.append(section);
  }

  checkbox(el("rulesFields"), dom, "enabled", "rulesEnabled", true);
  checkbox(el("rulesFields"), dom, "showHidden", "showHidden");

  const settings = el("settingsFields");
  select(settings, theme, "mode", "theme", ["dark","light","system","amoled"], "dark");
  select(settings, theme, "locale", "lang", [["ru","Русский"],["en","English"]], "ru");
  fraction(settings, theme, "fontScale", "scale", 1);
  select(settings, theme, "accentMode", "accent", ["panel", "system", ["custom","customAccent"]], "panel");
  field(settings, theme, "accentColor", "customAccent", {kind:"color", initial:"#319477"});
  number(settings, display, "saverSensorSec", "sensorPeriod", 10, 300, 10);
  const font = settings.lastElementChild.querySelector("input");
  font.min = 80;
  font.max = 160;
  checkbox(settings, gestures, "enabled", "gestures", true);
  checkbox(settings, display, "pill", "pill", true);
  checkbox(settings, display, "drop", "drop", true);
  checkbox(settings, display, "edges", "edges", true);
  checkbox(settings, display, "dropRight", "dropRight", true);
  number(settings, display, "dropSize", "dropSize", 24, 56, 40);
  fraction(settings, display, "dropY", "dropY", 0.62);

  const aux = el("assistantFields");
  select(aux, display, "assistMode", "assistMode", ["modal","full","app"], "modal");
  field(aux, display, "assistUrl", "url", {kind:"url", wide:true});
  field(aux, display, "assistApp", "assistApp", {max:400, wide:true});
  number(aux, display, "assistHeight", "assistHeight", 30, 90, 55);
  number(aux, display, "assistTimeout", "assistTimeout", 5, 600, 60);
  checkbox(aux, display, "assistLock", "assistLock", true);

  const weather = el("weatherFields");
  select(weather, display, "source", "source", [["NONE","—"],["OPEN_METEO","Open-Meteo"],["OPEN_WEATHER","OpenWeather"],["YANDEX","yandexWeather"]], "NONE");
  field(weather, display, "city", "city", {max:160});
  number(weather, display, "latitude", "latitude", -90, 90, undefined, "any");
  number(weather, display, "longitude", "longitude", -180, 180, undefined, "any");
}

function renderList(kind, focusIndex = -1) {
  const items = profile.dom[kind];
  const rule = kind === "rules";
  const list = el(rule ? "ruleList" : "bindingList");
  list.replaceChildren();
  if (!items.length) {
    const empty = document.createElement("p");
    empty.className = "empty";
    empty.textContent = t("noItems");
    list.append(empty);
  }
  for (const [index, item] of items.entries()) {
    const box = document.createElement("details");
    box.open = index === focusIndex;
    const head = document.createElement("summary");
    head.textContent = (rule ? item.selector : item.name || item.container) || t(rule ? "addRule" : "addBinding");
    const grid = document.createElement("div");
    grid.className = "grid";
    checkbox(grid, item, "enabled", "enabled", true);
    if (rule) {
      item.scope ??= {};
      select(grid, item, "action", "action", ["hide","remove","collapse","dim","blur","noClick"], "hide");
      field(grid, item.scope, "urlPattern", "scope", {max:400, wide:true, required:true});
      field(grid, item, "selector", "target", {max:500, wide:true, required:true});
      field(grid, item, "selectorAlternatives", "alternatives", {kind:"lines", max:4100, wide:true});
      select(grid, item, "mode", "criteria", ["css","jsText"], "css");
      field(grid, item, "text", "terms", {max:200});
    } else {
      field(grid, item, "name", "name", {max:120});
      field(grid, item, "urlPattern", "scope", {max:400, wide:true, required:true});
      for (const key of ["container","item","label","value"]) field(grid, item, key, key, {max:500, required:true});
      number(grid, item, "refreshSec", "interval", 10, 3600, 60);
      number(grid, item, "maxItems", "maximum", 1, 20, 12);
    }
    const actions = document.createElement("div");
    actions.className = "actions";
    const remove = document.createElement("button");
    remove.textContent = t("remove");
    remove.addEventListener("click", () => {
      items.splice(index, 1);
      changed();
      renderList(kind);
    });
    actions.append(remove);
    box.append(head, grid, actions);
    list.append(box);
  }
  el(rule ? "ruleAdd" : "bindingAdd").disabled = items.length >= (rule ? 100 : 20);
}

function normalized(input) {
  if (!input || input.schema !== 1 || typeof input.kiosk?.url !== "string") throw Error("invalid_profile");
  const next = structuredClone(input);
  for (const key of ["screen","gestures","theme","display","dom"]) {
    next[key] ??= {};
    if (typeof next[key] !== "object" || Array.isArray(next[key])) throw Error("invalid_profile");
  }
  for (const key of ["rules","bindings"]) {
    next.dom[key] ??= [];
    if (!Array.isArray(next.dom[key]) || next.dom[key].length > (key === "rules" ? 100 : 20) ||
        next.dom[key].some(item => !item || typeof item !== "object" || Array.isArray(item))) throw Error("invalid_profile");
  }
  return next;
}

function loadProfile(input, colors) {
  profile = normalized(input);
  const mode = profile.theme.mode;
  document.documentElement.dataset.theme = mode === "light" || mode === "system" ? mode : "dark";
  if (colors) {
    document.documentElement.dataset.theme = colors.mode;
    for (const role of ["base", "surface", "raised", "line", "text", "secondary", "muted", "accent", "ink", "error"]) {
      document.documentElement.style.setProperty("--" + role, colors[role]);
    }
  }
  language = profile.theme.locale === "en" ? "en" : "ru";
  translate();
  el("activeUrl").textContent = profile.kiosk.url;
  renderFields();
  renderList("rules");
  renderList("bindings");
  el("connect").hidden = true;
  el("console").hidden = false;
  connection(true);
}

async function request(path, method = "GET", data, code = token) {
  const headers = {};
  if (code) headers.Authorization = "Bearer " + code;
  if (data) headers["Content-Type"] = "application/json";
  const response = await fetch(path, {method, headers, body:data ? JSON.stringify(data) : undefined,
    cache:"no-store", credentials:"omit", redirect:"error", signal:AbortSignal.timeout(8500)});
  if (response.ok && path === "/preview") return response.blob();
  const body = await response.json();
  if (!response.ok) {
    if (code && response.status === 401) rememberToken("");
    throw Error(body.error ?? "HTTP " + response.status);
  }
  return body;
}

async function work(action) {
  if (busy) return;
  setBusy(true);
  try { await action(); }
  catch (error) {
    if (error.message === "panel_unavailable" || error.message === "session_closed") connection(false);
    report(error.message, true);
  } finally {
    setBusy(false);
    if (profile) {
      el("ruleAdd").disabled = profile.dom.rules.length >= 100;
      el("bindingAdd").disabled = profile.dom.bindings.length >= 20;
    }
  }
}

async function getProfile(code) {
  const data = await request("/config", "GET", undefined, code);
  loadProfile(data.profile, data.colors);
  showVolume(data.volume);
  rememberToken(code);
  revision = data.revision;
  dirty = false;
  report("online");
}

el("load").addEventListener("click", () => {
  const pin = el("pin").value.trim();
  if (!/^\d{6}$/.test(pin)) return report("pin_format", true);
  el("pin").value = "";
  work(async () => {
    const data = await request("/login", "POST", {pin}, "");
    await getProfile(data.token);
  });
});
el("pin").addEventListener("keydown", event => { if (event.key === "Enter") el("load").click(); });
el("refresh").addEventListener("click", () => {
  if (!dirty || confirm(t("confirmDiscard"))) work(() => getProfile(token));
});
el("save").addEventListener("click", () => {
  const invalid = Array.from(el("console").querySelectorAll("input,textarea,select")).find(input => !input.checkValidity());
  if (invalid) {
    for (let node = invalid.parentElement; node; node = node.parentElement) if (node.tagName === "DETAILS") node.open = true;
    invalid.reportValidity();
    return;
  }
  work(async () => {
    const data = await request("/config", "PUT", {revision, profile});
    loadProfile(data.profile, data.colors);
    revision = data.revision;
    dirty = false;
    report("saved");
  });
});
function showVolume(volume) {
  el("volumeControls").hidden = !volume;
  if (!volume) return;
  const slider = el("volume");
  slider.min = volume.min;
  slider.max = volume.max;
  slider.value = volume.level;
  el("volumeLevel").value = slider.value + " / " + slider.max;
}

function clearPreview() {
  const canvas = el("previewFrame");
  canvas.width = canvas.height = 0;
  canvas.hidden = el("hidePreview").hidden = true;
}
el("hidePreview").addEventListener("click", clearPreview);
window.addEventListener("pagehide", clearPreview);
el("previewPage").addEventListener("click", () => work(async () => {
  clearPreview();
  const frame = await createImageBitmap(await request("/preview"));
  try {
    const canvas = el("previewFrame");
    canvas.width = frame.width;
    canvas.height = frame.height;
    canvas.getContext("2d").drawImage(frame, 0, 0);
    canvas.hidden = el("hidePreview").hidden = false;
  } finally { frame.close(); }
}));

el("volume").addEventListener("input", event => {
  el("volumeLevel").value = event.target.value + " / " + event.target.max;
});
el("applyVolume").addEventListener("click", () => work(async () => {
  const reply = await request("/action", "POST", {action:"volume", level:el("volume").valueAsNumber});
  showVolume(reply.volume);
  report("done");
}));
for (const button of document.querySelectorAll("[data-command]")) {
  button.addEventListener("click", () => work(async () => {
    await request("/action", "POST", {action:button.dataset.command});
    report("done");
  }));
}
for (const link of el("navigation").querySelectorAll("a")) {
  link.addEventListener("click", () => {
    for (const other of el("navigation").querySelectorAll("a")) {
      other.classList.toggle("active", other === link);
      if (other === link) other.setAttribute("aria-current", "location");
      else other.removeAttribute("aria-current");
    }
  });
}
function add(kind) {
  const list = profile.dom[kind];
  const id = Array.from(crypto.getRandomValues(new Uint8Array(16)), value =>
    value.toString(16).padStart(2, "0")).join("");
  const url = new URL(profile.kiosk.url);
  const urlPattern = url.origin + url.pathname + "*";
  list.push(kind === "rules"
    ? {id, enabled:true, action:"hide", mode:"css", selector:"", scope:{urlPattern}}
    : {id, enabled:true, urlPattern, container:"", item:"", label:"", value:"", refreshSec:60, maxItems:12});
  changed();
  renderList(kind, list.length - 1);
}
el("ruleAdd").addEventListener("click", () => add("rules"));
el("bindingAdd").addEventListener("click", () => add("bindings"));
el("download").addEventListener("click", () => {
  const url = URL.createObjectURL(new Blob([JSON.stringify(profile, null, 2)], {type:"application/json"}));
  const link = document.createElement("a");
  link.href = url;
  link.download = "iot-kiosk.json";
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
});
el("import").addEventListener("click", () => {
  if (!dirty || confirm(t("confirmDiscard"))) el("upload").click();
});
el("upload").addEventListener("change", () => work(async () => {
  const file = el("upload").files[0];
  el("upload").value = "";
  if (!file) return;
  if (file.size > 512 * 1024) throw Error("profile_too_large");
  let incoming;
  try { incoming = JSON.parse(await file.text()); } catch (_) { throw Error("invalid_json"); }
  loadProfile(incoming);
  dirty = true;
  report("importReady");
}));
el("disconnect").addEventListener("click", () => {
  if (dirty && !confirm(t("confirmDiscard"))) return;
  rememberToken("");
  revision = "";
  profile = null;
  dirty = false;
  el("console").hidden = true;
  el("connect").hidden = false;
  el("connectMessage").textContent = "";
  el("message").textContent = "";
  connection(false);
  el("pin").focus();
});
translate();
connection(false);
try {
  const saved = sessionStorage.getItem(tabTokenKey);
  if (saved) work(() => getProfile(saved));
} catch (_) {
  // The user can still connect with the PIN.
}
