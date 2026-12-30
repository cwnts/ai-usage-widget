.pragma library

var THEMES = [
    ["crimson", "Crimson Noir (Black & Red)"],
    ["bloodglass", "Black & Red Glass"],
    ["oled", "OLED Void"],
    ["glass", "Obsidian Glass"],
    ["cyber", "Cyber Neon"],
    ["emerald", "Matrix Emerald"],
    ["amber", "Terminal Amber"],
    ["light", "Paper Light"],
    ["plasma", "Plasma Native"]
];

function palette(name, kirigamiTheme) {
    if (name === "bloodglass") {
        return {
            name: name,
            bg: "#080609",
            border: "#77EF233C",
            card: "#191014",
            cardBorder: "#38EF233C",
            text: "#FFF1F2",
            muted: "#FDA4AF",
            accent: "#FF2E4C",
            track: "#2B1920",
            mono: true
        };
    }
    if (name === "oled") {
        return {
            name: name,
            bg: "#0A0C11",
            border: "#1E2433",
            card: "#131722",
            cardBorder: "#1F2737",
            text: "#F8FAFC",
            muted: "#94A3B8",
            accent: "#60A5FA",
            track: "#232A3B",
            mono: false
        };
    }
    if (name === "glass") {
        return {
            name: name,
            bg: "#0F131C",
            border: "#2EFFFFFF",
            card: "#181E2B",
            cardBorder: "#1FFFFFFF",
            text: "#F1F5F9",
            muted: "#94A3B8",
            accent: "#60A5FA",
            track: "#263044",
            mono: false
        };
    }
    if (name === "cyber") {
        return {
            name: name,
            bg: "#090914",
            border: "#6622D3EE",
            card: "#121428",
            cardBorder: "#44E879F9",
            text: "#ECFEFF",
            muted: "#A5B4FC",
            accent: "#22D3EE",
            track: "#242847",
            mono: true
        };
    }
    if (name === "emerald") {
        return {
            name: name,
            bg: "#060B08",
            border: "#6610B981",
            card: "#0C1611",
            cardBorder: "#3310B981",
            text: "#ECFDF5",
            muted: "#6EE7B7",
            accent: "#10B981",
            track: "#183024",
            mono: true
        };
    }
    if (name === "amber") {
        return {
            name: name,
            bg: "#0B0905",
            border: "#66F59E0B",
            card: "#141008",
            cardBorder: "#33F59E0B",
            text: "#FFFBEB",
            muted: "#FCD34D",
            accent: "#F59E0B",
            track: "#30240E",
            mono: true
        };
    }
    if (name === "light") {
        return {
            name: name,
            bg: "#F8FAFC",
            border: "#CBD5E1",
            card: "#EEF2F7",
            cardBorder: "#DCE3EE",
            text: "#0F172A",
            muted: "#64748B",
            accent: "#2563EB",
            track: "#CBD5E1",
            mono: false
        };
    }
    if (name === "plasma" && kirigamiTheme) {
        return {
            name: name,
            bg: "transparent",
            border: "transparent",
            card: kirigamiTheme.alternateBackgroundColor,
            cardBorder: kirigamiTheme.disabledTextColor,
            text: kirigamiTheme.textColor,
            muted: kirigamiTheme.disabledTextColor,
            accent: kirigamiTheme.highlightColor,
            track: kirigamiTheme.backgroundColor,
            mono: false
        };
    }

    // Default: Crimson Noir (Black & Red)
    return {
        name: "crimson",
        bg: "#060608",
        border: "#6BEF233C",
        card: "#100C10",
        cardBorder: "#38EF233C",
        text: "#FFF1F2",
        muted: "#FDA4AF",
        accent: "#EF233C",
        track: "#2A141A",
        mono: true
    };
}

function providerColor(pal, id) {
    if (pal && pal.mono) {
        if (pal.name === "crimson" || pal.name === "bloodglass") {
            if (id === "codex") return "#EF233C";
            if (id === "claude" || id === "claudeAgent") return "#FB7185";
            if (id === "antigravity") return "#DC2626";
            return "#F43F5E";
        }
        if (pal.name === "emerald") {
            if (id === "codex") return "#10B981";
            if (id === "claude" || id === "claudeAgent") return "#34D399";
            if (id === "antigravity") return "#059669";
            return "#6EE7B7";
        }
        if (pal.name === "amber") {
            if (id === "codex") return "#F59E0B";
            if (id === "claude" || id === "claudeAgent") return "#FBBF24";
            if (id === "antigravity") return "#D97706";
            return "#FCD34D";
        }
        if (pal.name === "cyber") {
            if (id === "codex") return "#22D3EE";
            if (id === "claude" || id === "claudeAgent") return "#E879F9";
            if (id === "antigravity") return "#818CF8";
            return "#38BDF8";
        }
    }
    if (id === "codex") return "#10B981";
    if (id === "claude" || id === "claudeAgent") return "#E87A54";
    if (id === "antigravity") return "#60A5FA";
    if (id === "openrouter") return "#A855F7";
    if (id === "anthropic_api") return "#F97316";
    if (id === "openai_api") return "#14B8A6";
    return pal ? pal.accent : "#EF233C";
}

function barColor(pal, used, provColor) {
    if (used >= 95) return pal && pal.mono ? "#FF1E38" : "#EF4444";
    if (used >= 75) return pal && pal.mono ? "#F97316" : "#F59E0B";
    return provColor;
}

function fmtUsd(usd) {
    var n = Number(usd) || 0;
    if (n >= 1000) return "$" + (n / 1000).toFixed(2) + "k";
    if (n >= 100) return "$" + Math.round(n);
    return "$" + n.toFixed(2);
}

function fmtTokens(t) {
    var n = Number(t) || 0;
    if (n >= 1e9) return (n / 1e9).toFixed(2) + "B";
    if (n >= 1e6) return (n / 1e6).toFixed(1) + "M";
    if (n >= 1e3) return Math.round(n / 1e3) + "K";
    return String(Math.round(n));
}

function effectiveUsed(w, nowMs) {
    if (!w) return 0;
    if (w.resetsAt) {
        var ms = Date.parse(w.resetsAt);
        if (!isNaN(ms) && nowMs >= ms) return 0;
    }
    return Math.max(0, Math.min(100, Number(w.usedPercent) || 0));
}

function fmtCountdown(iso, nowMs) {
    if (!iso) return "";
    var ms = Date.parse(iso);
    if (isNaN(ms)) return "";
    var diff = ms - nowMs;
    if (diff <= 0) return "Reset";
    var mins = Math.floor(diff / 60000);
    if (mins < 1) return "<1m";
    if (mins < 60) return mins + "m";
    var hrs = Math.floor(mins / 60);
    var rm = mins % 60;
    if (hrs < 24) return rm > 0 ? hrs + "h " + rm + "m" : hrs + "h";
    var days = Math.floor(hrs / 24);
    var rh = hrs % 24;
    return rh > 0 ? days + "d " + rh + "h" : days + "d";
}

function fmtAge(iso, nowMs) {
    var ms = Date.parse(iso || "");
    if (isNaN(ms) || ms <= 0) return "";
    var mins = Math.max(0, Math.floor((nowMs - ms) / 60000));
    if (mins < 1) return "now";
    if (mins < 60) return mins + "m";
    var hrs = Math.floor(mins / 60);
    if (hrs < 24) return hrs + "h";
    return Math.floor(hrs / 24) + "d";
}

function shortWinLabel(w) {
    if (!w) return "";
    if (w.id === "gemini-5h") return "Gem 5h";
    if (w.id === "gemini-weekly") return "Gem Wk";
    if (w.id === "3p-5h") return "3P 5h";
    if (w.id === "3p-weekly") return "3P Wk";
    if (w.kind === "session") return "5h";
    if (w.kind === "weekly") return "Wk";
    return w.label || w.id;
}

function strToHex(str) {
    var bytes = unescape(encodeURIComponent(str));
    var out = "";
    for (var i = 0; i < bytes.length; i++) {
        var h = bytes.charCodeAt(i).toString(16);
        out += h.length < 2 ? "0" + h : h;
    }
    return out;
}
