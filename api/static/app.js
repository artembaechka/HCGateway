"use strict";

const API_ROOT = "/api/v2";
const STORAGE_KEYS = {
    token: "hcgateway.token",
    refresh: "hcgateway.refresh",
    expiry: "hcgateway.expiry",
    username: "hcgateway.username"
};

const stageTypes = {
    0: { name: "Неизвестно", className: "stage-unknown" },
    1: { name: "Бодрствование", className: "stage-awake" },
    2: { name: "Сон", className: "stage-sleeping" },
    3: { name: "Вне кровати", className: "stage-out" },
    4: { name: "Лёгкий", className: "stage-light" },
    5: { name: "Глубокий", className: "stage-deep" },
    6: { name: "REM", className: "stage-rem" }
};

const dateFormatter = new Intl.DateTimeFormat("ru-RU", {
    weekday: "long",
    day: "numeric",
    month: "long",
    year: "numeric"
});
const shortDateFormatter = new Intl.DateTimeFormat("ru-RU", {
    day: "numeric",
    month: "long"
});
const timeFormatter = new Intl.DateTimeFormat("ru-RU", {
    hour: "2-digit",
    minute: "2-digit"
});
const monthFormatter = new Intl.DateTimeFormat("ru-RU", { month: "short" });

const elements = {
    authView: document.querySelector("#auth-view"),
    dashboardView: document.querySelector("#dashboard-view"),
    loginForm: document.querySelector("#login-form"),
    loginButton: document.querySelector("#login-button"),
    loginError: document.querySelector("#login-error"),
    username: document.querySelector("#username"),
    password: document.querySelector("#password"),
    passwordToggle: document.querySelector("#password-toggle"),
    refreshButton: document.querySelector("#refresh-button"),
    previousPeriod: document.querySelector("#previous-period"),
    nextPeriod: document.querySelector("#next-period"),
    periodLabel: document.querySelector("#period-label"),
    yearSummary: document.querySelector("#year-summary"),
    heatmapChart: document.querySelector("#heatmap-chart"),
    monthLabels: document.querySelector("#month-labels"),
    heatmapGrid: document.querySelector("#heatmap-grid"),
    heatmapTooltip: document.querySelector("#heatmap-tooltip"),
    selectedDate: document.querySelector("#selected-date"),
    dayTotal: document.querySelector("#day-total"),
    sessionsList: document.querySelector("#sessions-list"),
    averageValue: document.querySelector("#average-value"),
    averageTrend: document.querySelector("#average-trend"),
    latestValue: document.querySelector("#latest-value"),
    latestCaption: document.querySelector("#latest-caption"),
    longestValue: document.querySelector("#longest-value"),
    longestCaption: document.querySelector("#longest-caption"),
    syncLabel: document.querySelector("#sync-label"),
    accountButton: document.querySelector("#account-button"),
    accountMenu: document.querySelector("#account-menu"),
    accountName: document.querySelector("#account-name"),
    avatar: document.querySelector("#avatar"),
    changePasswordButton: document.querySelector("#change-password-button"),
    logoutButton: document.querySelector("#logout-button"),
    passwordDialog: document.querySelector("#password-dialog"),
    passwordForm: document.querySelector("#password-form"),
    passwordDialogClose: document.querySelector("#password-dialog-close"),
    passwordCancelButton: document.querySelector("#password-cancel-button"),
    passwordSubmitButton: document.querySelector("#password-submit-button"),
    currentPassword: document.querySelector("#current-password"),
    newPassword: document.querySelector("#new-password"),
    confirmPassword: document.querySelector("#confirm-password"),
    passwordError: document.querySelector("#password-error"),
    timezoneLabel: document.querySelector("#timezone-label"),
    snackbar: document.querySelector("#snackbar")
};

const state = {
    sessions: [],
    days: new Map(),
    selectedDay: null,
    periodOffset: 0,
    snackbarTimer: null,
    loading: false
};

function getStored(key) {
    try {
        return sessionStorage.getItem(key);
    } catch (_) {
        return null;
    }
}

function setStored(key, value) {
    try {
        sessionStorage.setItem(key, value);
    } catch (_) {
        // Интерфейс продолжит работать до обновления страницы.
    }
}

function clearStoredSession() {
    try {
        Object.values(STORAGE_KEYS).forEach((key) => sessionStorage.removeItem(key));
    } catch (_) {
        // Данные сессии недоступны — очищать нечего.
    }
}

function parseJsonSafely(response) {
    return response.json().catch(() => ({}));
}

function dateKey(date) {
    const year = date.getFullYear();
    const month = String(date.getMonth() + 1).padStart(2, "0");
    const day = String(date.getDate()).padStart(2, "0");
    return `${year}-${month}-${day}`;
}

function dateFromKey(key) {
    const [year, month, day] = key.split("-").map(Number);
    return new Date(year, month - 1, day, 12);
}

function startOfDay(date) {
    return new Date(date.getFullYear(), date.getMonth(), date.getDate());
}

function addDays(date, amount) {
    const result = new Date(date);
    result.setDate(result.getDate() + amount);
    return result;
}

function calendarDayDistance(start, end) {
    const startUtc = Date.UTC(start.getFullYear(), start.getMonth(), start.getDate());
    const endUtc = Date.UTC(end.getFullYear(), end.getMonth(), end.getDate());
    return Math.round((endUtc - startUtc) / 86400000);
}

function shiftYears(date, amount) {
    const result = new Date(date);
    const originalMonth = result.getMonth();
    result.setFullYear(result.getFullYear() + amount);
    if (result.getMonth() !== originalMonth) {
        result.setDate(0);
    }
    return result;
}

function startOfWeek(date) {
    const result = startOfDay(date);
    const day = result.getDay() || 7;
    return addDays(result, 1 - day);
}

function capitalize(value) {
    return value ? value.charAt(0).toUpperCase() + value.slice(1) : value;
}

function formatDuration(milliseconds, compact = false) {
    if (!Number.isFinite(milliseconds) || milliseconds <= 0) {
        return "0 мин";
    }

    const totalMinutes = Math.round(milliseconds / 60000);
    const hours = Math.floor(totalMinutes / 60);
    const minutes = totalMinutes % 60;
    if (!hours) {
        return `${minutes} мин`;
    }
    if (!minutes || compact) {
        return minutes && compact ? `${hours} ч ${minutes} м` : `${hours} ч`;
    }
    return `${hours} ч ${minutes} мин`;
}

function formatSessionTime(session) {
    const sameDay = dateKey(session.start) === dateKey(session.end);
    if (sameDay) {
        return `${timeFormatter.format(session.start)} — ${timeFormatter.format(session.end)}`;
    }
    return `${shortDateFormatter.format(session.start)}, ${timeFormatter.format(session.start)} — ${shortDateFormatter.format(session.end)}, ${timeFormatter.format(session.end)}`;
}

function createElement(tag, className, text) {
    const element = document.createElement(tag);
    if (className) {
        element.className = className;
    }
    if (text !== undefined) {
        element.textContent = text;
    }
    return element;
}

function showSnackbar(message, isError = false) {
    window.clearTimeout(state.snackbarTimer);
    elements.snackbar.textContent = message;
    elements.snackbar.classList.toggle("is-error", isError);
    elements.snackbar.classList.remove("is-hidden");
    state.snackbarTimer = window.setTimeout(() => {
        elements.snackbar.classList.add("is-hidden");
    }, 4200);
}

function setLoginBusy(isBusy) {
    elements.loginButton.disabled = isBusy;
    const label = elements.loginButton.querySelector("span");
    label.textContent = isBusy ? "Входим…" : "Войти";
}

function setPasswordBusy(isBusy) {
    elements.passwordSubmitButton.disabled = isBusy;
    elements.passwordDialogClose.disabled = isBusy;
    elements.passwordCancelButton.disabled = isBusy;
    elements.currentPassword.disabled = isBusy;
    elements.newPassword.disabled = isBusy;
    elements.confirmPassword.disabled = isBusy;
    elements.passwordSubmitButton.querySelector("span").textContent = isBusy
        ? "Сохраняем…"
        : "Сменить пароль";
}

function setDashboardBusy(isBusy) {
    state.loading = isBusy;
    elements.refreshButton.disabled = isBusy;
    elements.refreshButton.classList.toggle("is-loading", isBusy);
    elements.previousPeriod.disabled = isBusy;
    elements.nextPeriod.disabled = isBusy || state.periodOffset >= 0;
    elements.syncLabel.textContent = isBusy ? "Обновляем данные…" : "Данные актуальны";
}

function saveAuth(payload, username) {
    setStored(STORAGE_KEYS.token, payload.token);
    setStored(STORAGE_KEYS.refresh, payload.refresh);
    setStored(STORAGE_KEYS.expiry, payload.expiry || "");
    setStored(STORAGE_KEYS.username, username);
}

function setAccountIdentity() {
    const username = getStored(STORAGE_KEYS.username) || "Профиль";
    elements.accountName.textContent = username;
    const initials = username
        .trim()
        .split(/\s+/)
        .slice(0, 2)
        .map((part) => part.charAt(0).toUpperCase())
        .join("") || "HC";
    elements.avatar.textContent = initials;
}

function showDashboard() {
    setAccountIdentity();
    elements.authView.classList.add("is-hidden");
    elements.dashboardView.classList.remove("is-hidden");
}

function showLogin(message = "") {
    closePasswordDialog();
    elements.dashboardView.classList.add("is-hidden");
    elements.authView.classList.remove("is-hidden");
    elements.loginError.textContent = message;
    elements.password.value = "";
    window.setTimeout(() => elements.username.focus(), 0);
}

function openPasswordDialog() {
    elements.accountMenu.classList.add("is-hidden");
    elements.accountButton.setAttribute("aria-expanded", "false");
    elements.passwordForm.reset();
    elements.passwordError.textContent = "";
    elements.passwordDialog.showModal();
    elements.currentPassword.focus();
}

function closePasswordDialog() {
    if (elements.passwordDialog.open) {
        elements.passwordDialog.close();
    }
}

function passwordErrorMessage(error) {
    const messages = {
        "invalid current password": "Текущий пароль указан неверно.",
        "new password must be at least 8 characters": "Новый пароль должен содержать не менее 8 символов.",
        "new password must be different": "Новый пароль должен отличаться от текущего.",
        "password is too long": "Пароль не должен быть длиннее 256 символов."
    };
    return messages[error] || "Не удалось сменить пароль. Попробуйте ещё раз.";
}

async function handlePasswordChange(event) {
    event.preventDefault();
    elements.passwordError.textContent = "";

    const currentPassword = elements.currentPassword.value;
    const newPassword = elements.newPassword.value;
    const confirmPassword = elements.confirmPassword.value;

    if (!currentPassword) {
        elements.passwordError.textContent = "Введите текущий пароль.";
        elements.currentPassword.focus();
        return;
    }
    if (newPassword.length < 8) {
        elements.passwordError.textContent = "Новый пароль должен содержать не менее 8 символов.";
        elements.newPassword.focus();
        return;
    }
    if (newPassword !== confirmPassword) {
        elements.passwordError.textContent = "Новые пароли не совпадают.";
        elements.confirmPassword.focus();
        return;
    }
    if (currentPassword === newPassword) {
        elements.passwordError.textContent = "Новый пароль должен отличаться от текущего.";
        elements.newPassword.focus();
        return;
    }

    setPasswordBusy(true);
    try {
        const response = await apiRequest("/password", {
            method: "PUT",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ currentPassword, newPassword })
        });
        const payload = await parseJsonSafely(response);
        if (!response.ok) {
            throw new Error(passwordErrorMessage(payload.error));
        }

        saveAuth(payload, getStored(STORAGE_KEYS.username) || "Профиль");
        closePasswordDialog();
        showSnackbar("Пароль изменён. Остальные сессии завершены.");
    } catch (error) {
        elements.passwordError.textContent = error.message || "Сервер временно недоступен.";
    } finally {
        setPasswordBusy(false);
    }
}

async function refreshAccessToken() {
    const refresh = getStored(STORAGE_KEYS.refresh);
    if (!refresh) {
        return false;
    }

    const response = await fetch(`${API_ROOT}/refresh`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ refresh })
    });
    const payload = await parseJsonSafely(response);
    if (!response.ok || !payload.token) {
        return false;
    }
    saveAuth(payload, getStored(STORAGE_KEYS.username) || "Профиль");
    return true;
}

async function apiRequest(path, options = {}, retry = true) {
    const token = getStored(STORAGE_KEYS.token);
    const headers = new Headers(options.headers || {});
    if (token) {
        headers.set("Authorization", `Bearer ${token}`);
    }

    const response = await fetch(`${API_ROOT}${path}`, { ...options, headers });
    if ((response.status === 401 || response.status === 403) && retry) {
        const refreshed = await refreshAccessToken();
        if (refreshed) {
            return apiRequest(path, options, false);
        }
        clearStoredSession();
        showLogin("Сессия завершилась. Войдите ещё раз.");
    }
    return response;
}

async function handleLogin(event) {
    event.preventDefault();
    elements.loginError.textContent = "";
    setLoginBusy(true);

    const username = elements.username.value.trim();
    const password = elements.password.value;

    if (!username) {
        elements.loginError.textContent = "Введите имя пользователя.";
        setLoginBusy(false);
        return;
    }

    try {
        const response = await fetch(`${API_ROOT}/login`, {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ username, password })
        });
        const payload = await parseJsonSafely(response);
        if (!response.ok) {
            const message = payload.error === "invalid password"
                ? "Неверный пароль. Проверьте данные и попробуйте снова."
                : "Не удалось войти. Проверьте имя пользователя и пароль.";
            throw new Error(message);
        }

        saveAuth(payload, username);
        showDashboard();
        await loadSleepData();
    } catch (error) {
        elements.loginError.textContent = error.message || "Сервер временно недоступен.";
    } finally {
        setLoginBusy(false);
    }
}

async function handleLogout() {
    elements.accountMenu.classList.add("is-hidden");
    try {
        await apiRequest("/revoke", { method: "DELETE" }, false);
    } catch (_) {
        // Выход всегда завершается локально, даже если сервер недоступен.
    } finally {
        clearStoredSession();
        state.sessions = [];
        state.days.clear();
        state.selectedDay = null;
        showLogin();
    }
}

function normalizeSessions(records) {
    if (!Array.isArray(records)) {
        return [];
    }

    return records.map((record) => {
        const start = new Date(record.start);
        const end = new Date(record.end);
        if (Number.isNaN(start.getTime()) || Number.isNaN(end.getTime()) || end <= start) {
            return null;
        }

        const data = record.data && typeof record.data === "object" ? record.data : {};
        return {
            id: String(record.id || record._id || `${record.start}-${record.end}`),
            start,
            end,
            duration: end.getTime() - start.getTime(),
            app: typeof record.app === "string" ? record.app : "Неизвестный источник",
            title: typeof data.title === "string" ? data.title : "",
            notes: typeof data.notes === "string" ? data.notes : "",
            stages: Array.isArray(data.stages) ? data.stages : []
        };
    }).filter(Boolean).sort((left, right) => right.end - left.end);
}

function groupSessionsByDay(sessions) {
    const days = new Map();
    sessions.forEach((session) => {
        // Ночь относится к дню пробуждения — так переход через полночь читается естественно.
        const key = dateKey(session.end);
        if (!days.has(key)) {
            days.set(key, { total: 0, sessions: [] });
        }
        const day = days.get(key);
        day.total += session.duration;
        day.sessions.push(session);
    });
    days.forEach((day) => day.sessions.sort((left, right) => left.start - right.start));
    return days;
}

async function loadSleepData() {
    if (state.loading) {
        return;
    }
    setDashboardBusy(true);

    try {
        const response = await apiRequest("/fetch/sleepSession", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ queries: {}, limit: 0 })
        });
        if (!response.ok) {
            const payload = await parseJsonSafely(response);
            throw new Error(payload.error || "Не удалось загрузить сон");
        }

        state.sessions = normalizeSessions(await response.json());
        state.days = groupSessionsByDay(state.sessions);
        if (!state.selectedDay) {
            state.selectedDay = state.sessions.length ? dateKey(state.sessions[0].end) : dateKey(new Date());
        }
        renderStats();
        renderHeatmap();
        renderDayDetails(state.selectedDay);
        elements.syncLabel.textContent = `Обновлено в ${timeFormatter.format(new Date())}`;
    } catch (error) {
        if (!elements.dashboardView.classList.contains("is-hidden")) {
            showSnackbar(error.message || "Не удалось загрузить данные сна", true);
        }
    } finally {
        setDashboardBusy(false);
    }
}

function averageForRange(start, end) {
    const totals = [];
    state.days.forEach((day, key) => {
        const date = dateFromKey(key);
        if (date >= start && date <= end) {
            totals.push(day.total);
        }
    });
    if (!totals.length) {
        return 0;
    }
    return totals.reduce((sum, value) => sum + value, 0) / totals.length;
}

function renderStats() {
    const today = startOfDay(new Date());
    const currentStart = addDays(today, -29);
    const previousStart = addDays(today, -59);
    const previousEnd = addDays(today, -30);
    const currentAverage = averageForRange(currentStart, today);
    const previousAverage = averageForRange(previousStart, previousEnd);

    elements.averageValue.textContent = currentAverage ? formatDuration(currentAverage, true) : "—";
    elements.averageTrend.classList.remove("is-positive", "is-negative");
    if (currentAverage && previousAverage) {
        const change = Math.round(((currentAverage - previousAverage) / previousAverage) * 100);
        elements.averageTrend.textContent = `${change >= 0 ? "+" : ""}${change}%`;
        elements.averageTrend.classList.add(change >= 0 ? "is-positive" : "is-negative");
    } else {
        elements.averageTrend.textContent = "—";
    }

    if (state.sessions.length) {
        elements.latestValue.textContent = formatDuration(state.sessions[0].duration, true);
        elements.latestCaption.textContent = capitalize(shortDateFormatter.format(state.sessions[0].end));
    } else {
        elements.latestValue.textContent = "—";
        elements.latestCaption.textContent = "Нет данных";
    }

    const longest = state.sessions.reduce((current, session) => {
        return !current || session.duration > current.duration ? session : current;
    }, null);
    elements.longestValue.textContent = longest ? formatDuration(longest.duration, true) : "—";
    elements.longestCaption.textContent = longest
        ? capitalize(shortDateFormatter.format(longest.end))
        : "Нет данных";
}

function heatmapRange() {
    const today = startOfDay(new Date());
    const year = shiftYears(today, state.periodOffset).getFullYear();
    const rangeStart = new Date(year, 0, 1);
    const rangeEnd = state.periodOffset === 0 ? today : new Date(year, 11, 31);
    const gridStart = startOfWeek(rangeStart);
    const gridEnd = addDays(startOfWeek(rangeEnd), 6);
    const dayCount = calendarDayDistance(gridStart, gridEnd) + 1;
    return {
        year,
        rangeStart,
        rangeEnd,
        gridStart,
        gridEnd,
        weekCount: dayCount / 7
    };
}

function intensityLevel(total, maximum) {
    if (!total || !maximum) {
        return 0;
    }
    return Math.max(1, Math.min(5, Math.ceil((total / maximum) * 5)));
}

function renderMonthLabels(gridStart, year, lastMonth) {
    elements.monthLabels.replaceChildren();
    for (let month = 0; month <= lastMonth; month += 1) {
        const monthStart = new Date(year, month, 1);
        const column = Math.floor(calendarDayDistance(gridStart, startOfWeek(monthStart)) / 7) + 1;
        const label = createElement("span", "", capitalize(monthFormatter.format(monthStart).replace(".", "")));
        label.style.gridColumn = String(column);
        elements.monthLabels.append(label);
    }
}

function renderHeatmap() {
    const { year, rangeStart, rangeEnd, gridStart, weekCount } = heatmapRange();
    const today = startOfDay(new Date());
    const visibleSessions = state.sessions.filter((session) => {
        const wakeDate = startOfDay(session.end);
        return wakeDate >= rangeStart && wakeDate <= rangeEnd;
    });
    const maximum = visibleSessions.length
        ? Math.max(...visibleSessions.map((session) => session.duration))
        : 0;

    elements.periodLabel.textContent = String(year);
    elements.yearSummary.textContent = state.periodOffset === 0
        ? `С 1 января по ${shortDateFormatter.format(today)}`
        : `С 1 января по 31 декабря ${year}`;
    elements.nextPeriod.disabled = state.loading || state.periodOffset >= 0;
    elements.heatmapChart.style.setProperty("--week-count", String(weekCount));
    renderMonthLabels(gridStart, year, rangeEnd.getMonth());
    elements.heatmapGrid.replaceChildren();

    for (let index = 0; index < weekCount * 7; index += 1) {
        const date = addDays(gridStart, index);
        const key = dateKey(date);
        const day = state.days.get(key);
        const total = day ? day.total : 0;
        const longestSession = day
            ? Math.max(...day.sessions.map((session) => session.duration))
            : 0;
        const level = intensityLevel(longestSession, maximum);
        const cell = createElement("button", `heatmap-cell level-${level}`);
        cell.type = "button";
        cell.dataset.date = key;
        cell.setAttribute("role", "gridcell");
        cell.setAttribute("aria-label", `${capitalize(dateFormatter.format(date))}: ${total ? `${formatDuration(total)}, ${day.sessions.length} ${sessionWord(day.sessions.length)}` : "нет данных"}`);

        if (day) {
            cell.classList.add("has-data");
            cell.style.setProperty("--cell-delay", `${Math.min(Math.floor(index / 7) * 6, 260)}ms`);
        }

        if (date.getFullYear() !== year) {
            cell.classList.add("is-outside-year");
            cell.disabled = true;
        } else if (date > today) {
            cell.classList.add("is-future");
            cell.disabled = true;
        } else {
            cell.addEventListener("mouseenter", () => showTooltip(cell, key));
            cell.addEventListener("focus", () => showTooltip(cell, key));
            cell.addEventListener("mouseleave", hideTooltip);
            cell.addEventListener("blur", hideTooltip);
            cell.addEventListener("click", () => selectDay(key, cell));
        }
        if (key === state.selectedDay) {
            cell.classList.add("is-selected");
        }
        elements.heatmapGrid.append(cell);
    }

}

function showTooltip(cell, key) {
    const date = dateFromKey(key);
    const day = state.days.get(key);
    elements.heatmapTooltip.replaceChildren();
    elements.heatmapTooltip.append(
        createElement("span", "tooltip-date", capitalize(dateFormatter.format(date)))
    );

    if (!day) {
        elements.heatmapTooltip.append(createElement("span", "tooltip-empty", "Нет записей сна"));
    } else {
        elements.heatmapTooltip.append(
            createElement("span", "tooltip-total", `Всего ${formatDuration(day.total)} · ${day.sessions.length} ${sessionWord(day.sessions.length)}`)
        );
        const list = createElement("div", "tooltip-sessions");
        day.sessions.forEach((session) => {
            const row = createElement("span", "tooltip-session");
            row.append(
                createElement("span", "", `${timeFormatter.format(session.start)} — ${timeFormatter.format(session.end)}`),
                createElement("strong", "", formatDuration(session.duration, true))
            );
            list.append(row);
        });
        elements.heatmapTooltip.append(list);
    }

    elements.heatmapTooltip.classList.remove("is-hidden");
    const cellRect = cell.getBoundingClientRect();
    const tooltipRect = elements.heatmapTooltip.getBoundingClientRect();
    const left = Math.max(12, Math.min(window.innerWidth - tooltipRect.width - 12, cellRect.left + (cellRect.width - tooltipRect.width) / 2));
    const above = cellRect.top - tooltipRect.height - 10;
    const top = above > 8 ? above : cellRect.bottom + 10;
    elements.heatmapTooltip.style.left = `${Math.round(left)}px`;
    elements.heatmapTooltip.style.top = `${Math.round(top)}px`;
}

function hideTooltip() {
    elements.heatmapTooltip.classList.add("is-hidden");
}

function sessionWord(count) {
    const mod10 = count % 10;
    const mod100 = count % 100;
    if (mod10 === 1 && mod100 !== 11) {
        return "сессия";
    }
    if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) {
        return "сессии";
    }
    return "сессий";
}

function selectDay(key, cell) {
    state.selectedDay = key;
    document.querySelectorAll(".heatmap-cell.is-selected").forEach((selected) => {
        selected.classList.remove("is-selected");
    });
    if (cell) {
        cell.classList.add("is-selected");
    }
    renderDayDetails(key);
    if (window.matchMedia("(max-width: 820px)").matches) {
        document.querySelector("#details-card").scrollIntoView({ behavior: "smooth", block: "start" });
    }
}

function renderDayDetails(key) {
    const date = dateFromKey(key);
    const day = state.days.get(key);
    elements.selectedDate.textContent = capitalize(dateFormatter.format(date));
    elements.dayTotal.textContent = day ? formatDuration(day.total) : "—";
    elements.sessionsList.replaceChildren();

    if (!day) {
        const empty = createElement("div", "empty-day");
        const content = createElement("div");
        const icon = document.createElementNS("http://www.w3.org/2000/svg", "svg");
        icon.setAttribute("viewBox", "0 0 24 24");
        const path = document.createElementNS("http://www.w3.org/2000/svg", "path");
        path.setAttribute("d", "M18.7 15.2A7.4 7.4 0 0 1 9.4 5.9a7.5 7.5 0 1 0 9.3 9.3Z");
        icon.append(path);
        content.append(
            icon,
            createElement("strong", "", "В этот день записей нет"),
            createElement("p", "", "Выберите другую точку на карте сна.")
        );
        empty.append(content);
        elements.sessionsList.append(empty);
        return;
    }

    day.sessions.forEach((session, index) => {
        elements.sessionsList.append(renderSession(session, index));
    });
}

function renderSession(session, index) {
    const item = createElement("article", "session-item");
    item.style.setProperty("--session-delay", `${Math.min(index * 45, 180)}ms`);
    const overview = createElement("div", "session-overview");
    const copy = createElement("div");
    const title = session.title || (session.duration < 3 * 60 * 60 * 1000 ? "Дневной сон" : "Ночной сон");
    copy.append(
        createElement("h3", "session-title", title),
        createElement("p", "session-time", formatSessionTime(session)),
        createElement("strong", "session-duration", formatDuration(session.duration)),
        createElement("span", "session-source", `Источник: ${session.app}`)
    );
    if (session.notes) {
        copy.append(createElement("span", "session-notes", session.notes));
    }
    overview.append(createElement("span", "session-index", String(index + 1).padStart(2, "0")), copy);
    item.append(overview, renderStages(session));
    return item;
}

function renderStages(session) {
    const panel = createElement("div", "stage-panel");
    const validStages = session.stages.map((stage) => {
        const start = new Date(stage.startTime);
        const end = new Date(stage.endTime);
        const type = Number(stage.stage);
        if (Number.isNaN(start.getTime()) || Number.isNaN(end.getTime()) || end <= start) {
            return null;
        }
        return { start, end, type, info: stageTypes[type] || stageTypes[0] };
    }).filter(Boolean).sort((left, right) => left.start - right.start);

    if (!validStages.length) {
        panel.append(createElement("p", "no-stages", "Данные о фазах сна не переданы источником."));
        return panel;
    }

    const labels = createElement("div", "stage-labels");
    labels.append(
        createElement("span", "", timeFormatter.format(session.start)),
        createElement("span", "", "Фазы сна"),
        createElement("span", "", timeFormatter.format(session.end))
    );
    const track = createElement("div", "stage-track");
    const usedTypes = new Map();

    validStages.forEach((stage) => {
        const clampedStart = Math.max(session.start.getTime(), stage.start.getTime());
        const clampedEnd = Math.min(session.end.getTime(), stage.end.getTime());
        if (clampedEnd <= clampedStart) {
            return;
        }
        const segment = createElement("span", `stage-segment ${stage.info.className}`);
        segment.style.left = `${((clampedStart - session.start.getTime()) / session.duration) * 100}%`;
        segment.style.width = `${((clampedEnd - clampedStart) / session.duration) * 100}%`;
        segment.title = `${stage.info.name}: ${formatDuration(clampedEnd - clampedStart)}`;
        track.append(segment);
        usedTypes.set(stage.type, stage.info);
    });

    const legend = createElement("div", "stage-legend");
    usedTypes.forEach((info) => {
        const entry = createElement("span");
        entry.append(createElement("i", info.className), document.createTextNode(info.name));
        legend.append(entry);
    });
    panel.append(labels, track, legend);
    return panel;
}

function changePeriod(delta) {
    state.periodOffset = Math.min(0, state.periodOffset + delta);
    renderHeatmap();
}

function initializeEvents() {
    elements.loginForm.addEventListener("submit", handleLogin);
    elements.passwordToggle.addEventListener("click", () => {
        const visible = elements.password.type === "text";
        elements.password.type = visible ? "password" : "text";
        elements.passwordToggle.classList.toggle("is-visible", !visible);
        elements.passwordToggle.setAttribute("aria-label", visible ? "Показать пароль" : "Скрыть пароль");
    });
    elements.refreshButton.addEventListener("click", loadSleepData);
    elements.previousPeriod.addEventListener("click", () => changePeriod(-1));
    elements.nextPeriod.addEventListener("click", () => changePeriod(1));
    elements.accountButton.addEventListener("click", () => {
        const willOpen = elements.accountMenu.classList.contains("is-hidden");
        elements.accountMenu.classList.toggle("is-hidden", !willOpen);
        elements.accountButton.setAttribute("aria-expanded", String(willOpen));
    });
    elements.changePasswordButton.addEventListener("click", openPasswordDialog);
    elements.passwordForm.addEventListener("submit", handlePasswordChange);
    elements.passwordDialogClose.addEventListener("click", closePasswordDialog);
    elements.passwordCancelButton.addEventListener("click", closePasswordDialog);
    elements.passwordDialog.addEventListener("close", () => {
        elements.passwordForm.reset();
        elements.passwordError.textContent = "";
    });
    elements.passwordDialog.addEventListener("click", (event) => {
        if (event.target === elements.passwordDialog) {
            closePasswordDialog();
        }
    });
    elements.logoutButton.addEventListener("click", handleLogout);
    document.addEventListener("click", (event) => {
        if (!event.target.closest(".account-actions")) {
            elements.accountMenu.classList.add("is-hidden");
            elements.accountButton.setAttribute("aria-expanded", "false");
        }
        if (!event.target.closest(".heatmap-cell")) {
            hideTooltip();
        }
    });
}

async function initialize() {
    initializeEvents();
    const timezone = Intl.DateTimeFormat().resolvedOptions().timeZone;
    elements.timezoneLabel.textContent = `Время: ${timezone || "локальное"}`;

    if (getStored(STORAGE_KEYS.token)) {
        showDashboard();
        await loadSleepData();
    } else {
        showLogin();
    }
}

initialize();
