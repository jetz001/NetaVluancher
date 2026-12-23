#!/usr/bin/env python3
"""
NetaV Vehicle Health Check MCP Server (Read-Only, Pure Python stdlib)

Speaks standard MCP JSON-RPC 2.0 over stdio so AI assistants can inspect
a connected Neta V head unit (via ADB) and evaluate real battery/efficiency data.
Never sends write/reset CAN or OBD commands and never fabricates telemetry.
"""

from __future__ import annotations

import json
import math
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path
from typing import Any

SERVER_NAME = "netav-vehicle-harness"
SERVER_VERSION = "0.1.0"
PROTOCOL_VERSION = "2024-11-05"
LAUNCHER_PKG = "com.netav.safelauncher"

KNOWN_APPS = {
    "maps": ["com.google.android.apps.maps", "com.waze", "net.osmand.plus", "net.osmand"],
    "android_auto": ["gb.xxy.hr", "de.knieriem.openheadunit", "com.google.android.projection.gearhead"],
    "carplay": ["cn.manstep.phonemirrorBox", "com.zjinnova.zlink"],
    "obd": ["com.ovz.carscanner", "org.prowl.torque"],
}


def find_adb() -> str | None:
    adb = shutil.which("adb")
    if adb:
        return adb
    candidates: list[Path] = []
    for env_key in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        root = os.environ.get(env_key)
        if root:
            candidates.append(Path(root) / "platform-tools" / ("adb.exe" if os.name == "nt" else "adb"))
    local_app_data = os.environ.get("LOCALAPPDATA")
    if local_app_data:
        candidates.append(Path(local_app_data) / "Android" / "Sdk" / "platform-tools" / "adb.exe")
    for path in candidates:
        if path.is_file():
            return str(path)
    return None


def run_adb(args: list[str], timeout: int = 10) -> tuple[int, str, str]:
    adb = find_adb()
    if not adb:
        return (127, "", "adb not found in PATH")
    try:
        proc = subprocess.run(
            [adb, *args],
            capture_output=True,
            text=True,
            timeout=timeout,
            encoding="utf-8",
            errors="replace",
        )
        return (proc.returncode, proc.stdout.strip(), proc.stderr.strip())
    except Exception as exc:
        return (1, "", str(exc))


def connected_devices() -> list[str]:
    code, out, _ = run_adb(["devices"])
    if code != 0:
        return []
    devices: list[str] = []
    for line in out.splitlines()[1:]:
        parts = line.strip().split()
        if len(parts) >= 2 and parts[1] == "device":
            devices.append(parts[0])
    return devices


def check_headunit_display(device: str | None = None) -> dict[str, Any]:
    devs = [device] if device else connected_devices()
    if not devs:
        return {"status": "not_connected", "message": "No ADB device connected."}
    target = devs[0]
    _, size_out, _ = run_adb(["-s", target, "shell", "wm", "size"])
    _, dens_out, _ = run_adb(["-s", target, "shell", "wm", "density"])
    _, sdk_out, _ = run_adb(["-s", target, "shell", "getprop", "ro.build.version.sdk"])
    _, rel_out, _ = run_adb(["-s", target, "shell", "getprop", "ro.build.version.release"])
    _, abi_out, _ = run_adb(["-s", target, "shell", "getprop", "ro.product.cpu.abi"])
    return {
        "status": "ok",
        "device": target,
        "android_release": rel_out,
        "sdk": sdk_out,
        "cpu_abi": abi_out,
        "wm_size": size_out,
        "wm_density": dens_out,
    }


def get_live_gps_fix(device: str | None = None) -> dict[str, Any]:
    """Read live VK-162 GPS fix (lat, lon, speed, bearing, accuracy) from Android dumpsys location (Read-Only)."""
    devs = [device] if device else connected_devices()
    if not devs:
        return {"status": "not_connected", "message": "No ADB device connected."}
    target = devs[0]
    code, out, err = run_adb(["-s", target, "shell", "dumpsys", "location"], timeout=10)
    if code != 0:
        return {"status": "error", "device": target, "error": err or out}
    # Prefer live MockProviders.gps (VK-162 bridge) over stale Last Known Locations
    section = out.split("Mock Providers:", 1)[1] if "Mock Providers:" in out else out
    m = re.search(
        r"Location\[gps\s+([-\d.]+),([-\d.]+)(?:\s+hAcc=([\d.]+))?.*?vel=([\d.]+)(?:\s+bear=([\d.]+))?",
        section,
        re.IGNORECASE | re.DOTALL,
    )
    if not m:
        m = re.search(r"Location\[gps\s+([-\d.]+),([-\d.]+)", out, re.IGNORECASE)
    if not m:
        return {"status": "no_fix", "device": target, "message": "ไม่พบพิกัดจาก VK-162"}
    lat = float(m.group(1))
    lon = float(m.group(2))
    h_acc = float(m.group(3)) if m.lastindex and m.lastindex >= 3 and m.group(3) else None
    vel_ms = float(m.group(4)) if m.lastindex and m.lastindex >= 4 and m.group(4) else None
    bearing = float(m.group(5)) if m.lastindex and m.lastindex >= 5 and m.group(5) else None
    return {
        "status": "ok",
        "device": target,
        "latitude": lat,
        "longitude": lon,
        "accuracy_m": h_acc,
        "speed_kmh": round(vel_ms * 3.6, 1) if vel_ms is not None else None,
        "bearing_deg": round(bearing, 1) if bearing is not None else None,
        "source": "vk162_mock_bridge" if "Mock Providers:" in out else "location_manager",
    }


def check_gps_status(device: str | None = None) -> dict[str, Any]:
    devs = [device] if device else connected_devices()
    if not devs:
        return {"status": "not_connected", "message": "No ADB device connected."}
    target = devs[0]
    code, out, err = run_adb(["-s", target, "shell", "dumpsys", "location"], timeout=15)
    if code != 0:
        return {"status": "error", "device": target, "error": err or out}
    has_gps_provider = "gps provider:" in out.lower() or "gps:" in out.lower()
    has_net_provider = "network provider:" in out.lower() or "network:" in out.lower()
    last_fix_match = re.search(r"Location\[gps\s+([-\d.]+),([-\d.]+)", out, re.IGNORECASE)
    verdict = (
        "ready"
        if last_fix_match
        else ("provider_present_waiting_fix" if has_gps_provider else "gps_provider_missing")
    )
    return {
        "status": "ok" if last_fix_match else "warning",
        "device": target,
        "verdict": verdict,
        "gps_provider_found": has_gps_provider,
        "network_provider_found": has_net_provider,
        "last_gps_lat_lon": [float(last_fix_match.group(1)), float(last_fix_match.group(2))] if last_fix_match else None,
    }


def check_installed_apps(device: str | None = None) -> dict[str, Any]:
    devs = [device] if device else connected_devices()
    if not devs:
        return {"status": "not_connected", "message": "No ADB device connected."}
    target = devs[0]
    code, out, err = run_adb(["-s", target, "shell", "pm", "list", "packages"])
    if code != 0:
        return {"status": "error", "device": target, "error": err or out}
    installed = {line.replace("package:", "").strip() for line in out.splitlines() if line.startswith("package:")}
    found = {
        group: [pkg for pkg in pkgs if pkg in installed]
        for group, pkgs in KNOWN_APPS.items()
    }
    return {
        "status": "ok",
        "device": target,
        "netav_launcher_installed": LAUNCHER_PKG in installed,
        "companion_apps": found,
    }


def check_launcher_health(device: str | None = None) -> dict[str, Any]:
    devs = [device] if device else connected_devices()
    if not devs:
        return {"status": "not_connected", "message": "No ADB device connected."}
    target = devs[0]
    _, crash_out, _ = run_adb(["-s", target, "shell", "logcat", "-d", "-b", "crash", "-t", "50"])
    has_launcher_crash = LAUNCHER_PKG in crash_out
    _, app_log, _ = run_adb(["-s", target, "shell", "run-as", LAUNCHER_PKG, "cat", "files/safe_launcher_logs.txt"])
    return {
        "status": "error" if has_launcher_crash else "ok",
        "device": target,
        "launcher_crash_detected": has_launcher_crash,
        "crash_excerpt": crash_out[:1200] if crash_out else "",
        "app_log_tail": app_log[-1000:] if app_log and "not debuggable" not in app_log else "",
    }


def evaluate_battery_health(
    aux_12v_voltage: float | None = None,
    is_ready_or_charging: bool = False,
    hv_soh_percent: float | None = None,
    hv_delta_mv: int | None = None,
    bcu_latency_ms: int | None = None,
    cell_voltages: list[float] | None = None,
) -> dict[str, Any]:
    result: dict[str, Any] = {"status": "ok", "checks": {}}

    if aux_12v_voltage is not None:
        if is_ready_or_charging:
            v_status = "NORMAL" if 13.2 <= aux_12v_voltage <= 14.8 else ("WATCH" if 12.8 <= aux_12v_voltage <= 15.1 else "LOW")
        else:
            v_status = "NORMAL" if aux_12v_voltage >= 12.4 else ("WATCH" if aux_12v_voltage >= 11.9 else "LOW")
        result["checks"]["aux_12v"] = {"voltage": aux_12v_voltage, "ready_or_charging": is_ready_or_charging, "level": v_status}

    if hv_soh_percent is not None:
        soh_status = "NORMAL" if hv_soh_percent >= 90.0 else ("WATCH" if hv_soh_percent >= 80.0 else "LOW")
        result["checks"]["hv_soh"] = {"soh_percent": hv_soh_percent, "level": soh_status}

    if hv_delta_mv is not None:
        d_status = "NORMAL" if hv_delta_mv <= 15 else ("WATCH" if hv_delta_mv <= 30 else "LOW")
        result["checks"]["hv_delta_mv"] = {"delta_mv": hv_delta_mv, "level": d_status}

    if bcu_latency_ms is not None:
        l_status = "NORMAL" if bcu_latency_ms <= 120 else ("WATCH" if bcu_latency_ms <= 300 else "LOW")
        result["checks"]["bcu_latency_ms"] = {"latency_ms": bcu_latency_ms, "level": l_status}

    if cell_voltages:
        normalized = [v / 1000.0 if 1500.0 <= v <= 4500.0 else v for v in cell_voltages if 1.5 <= v <= 4.5 or 1500.0 <= v <= 4500.0]
        if normalized:
            avg_v = sum(normalized) / len(normalized)
            min_v = min(normalized)
            max_v = max(normalized)
            delta_mv = round((max_v - min_v) * 1000.0)
            normal = watch = warning = 0
            flagged: list[dict[str, Any]] = []
            for idx, v in enumerate(normalized, start=1):
                diff_mv = (v - avg_v) * 1000.0
                if v < 2.80 or v > 3.65 or abs(diff_mv) > 30.0:
                    warning += 1
                    flagged.append({"cell": idx, "voltage": round(v, 3), "diff_mv": round(diff_mv, 1), "level": "LOW"})
                elif abs(diff_mv) > 15.0 or v < 3.00 or v > 3.55:
                    watch += 1
                    flagged.append({"cell": idx, "voltage": round(v, 3), "diff_mv": round(diff_mv, 1), "level": "WATCH"})
                else:
                    normal += 1
            result["checks"]["cell_pack"] = {
                "cell_count": len(normalized),
                "min_v": round(min_v, 3),
                "avg_v": round(avg_v, 3),
                "max_v": round(max_v, 3),
                "delta_mv": delta_mv,
                "normal_count": normal,
                "watch_count": watch,
                "warning_count": warning,
                "flagged_cells": flagged[:20],
            }

    levels = [c["level"] for c in result["checks"].values() if isinstance(c, dict) and "level" in c]
    if "cell_pack" in result["checks"]:
        cp = result["checks"]["cell_pack"]
        if cp["warning_count"] > 0:
            levels.append("LOW")
        elif cp["watch_count"] > 0:
            levels.append("WATCH")
    if "LOW" in levels:
        result["overall_level"] = "LOW"
    elif "WATCH" in levels:
        result["overall_level"] = "WATCH"
    elif levels:
        result["overall_level"] = "NORMAL"
    else:
        result["overall_level"] = "UNKNOWN"
    return result


def calculate_ev_efficiency(
    soc_start_percent: float,
    soc_end_percent: float,
    distance_km: float,
    battery_capacity_kwh: float = 38.5,
    baht_per_kwh: float = 4.50,
) -> dict[str, Any]:
    if not (0.0 <= soc_start_percent <= 100.0 and 0.0 <= soc_end_percent <= 100.0):
        return {"status": "error", "error": "SOC values must be between 0 and 100."}
    if soc_start_percent <= soc_end_percent:
        return {"status": "error", "error": "soc_start_percent must be greater than soc_end_percent."}
    if distance_km <= 0.0 or battery_capacity_kwh <= 0.0:
        return {"status": "error", "error": "distance_km and battery_capacity_kwh must be > 0."}
    energy_kwh = ((soc_start_percent - soc_end_percent) / 100.0) * battery_capacity_kwh
    kwh_per_km = energy_kwh / distance_km
    km_per_kwh = distance_km / energy_kwh
    total_cost = energy_kwh * baht_per_kwh
    baht_per_km = total_cost / distance_km
    return {
        "status": "ok",
        "energy_used_kwh": round(energy_kwh, 3),
        "kwh_per_km": round(kwh_per_km, 4),
        "km_per_kwh": round(km_per_kwh, 2),
        "kwh_per_100km": round(kwh_per_km * 100.0, 2),
        "wh_per_km": round(kwh_per_km * 1000.0, 1),
        "total_cost_baht": round(total_cost, 2),
        "baht_per_km": round(baht_per_km, 3),
    }


MEDIA_KEYEVENTS = {
    "play_pause": "KEYCODE_MEDIA_PLAY_PAUSE",
    "next": "KEYCODE_MEDIA_NEXT",
    "previous": "KEYCODE_MEDIA_PREVIOUS",
    "prev": "KEYCODE_MEDIA_PREVIOUS",
    "vol_up": "KEYCODE_VOLUME_UP",
    "vol_down": "KEYCODE_VOLUME_DOWN",
    "mute": "KEYCODE_VOLUME_MUTE",
}

SAFE_APP_TARGETS = {
    "radio": ["com.ts.dvdplayer", "com.ts.MainUI"],
    "music": ["com.google.android.apps.youtube.music", "com.spotify.music"],
    "youtube": ["vbox.com.google.android.youtube", "com.google.android.youtube"],
    "hur": ["gb.xxy.hr"],
    "android_auto": ["gb.xxy.hr", "de.knieriem.openheadunit"],
    "line": ["jp.naver.line.android", "com.linecorp.linelite"],
    "settings": ["com.android.settings"],
}


def media_control(action: str, device: str | None = None) -> dict[str, Any]:
    """Send safe standard Android media/volume keyevent via ADB (never touches CAN/ECU)."""
    key = (action or "").strip().lower()
    keycode = MEDIA_KEYEVENTS.get(key)
    if not keycode:
        return {"status": "error", "error": f"Unsupported action '{action}'. Use: {sorted(MEDIA_KEYEVENTS.keys())}"}
    devs = [device] if device else connected_devices()
    if not devs:
        return {"status": "not_connected", "message": "No ADB device connected."}
    target = devs[0]
    code, out, err = run_adb(["-s", target, "shell", "input", "keyevent", keycode])
    return {
        "status": "ok" if code == 0 else "error",
        "device": target,
        "action": key,
        "keycode": keycode,
        "error": err if code != 0 else "",
    }


def open_car_app(target: str, device: str | None = None) -> dict[str, Any]:
    """Open an allowlisted safe app on the Neta V head unit via ADB (never disables OEM apps)."""
    key = (target or "").strip().lower()
    candidates = SAFE_APP_TARGETS.get(key)
    if not candidates:
        return {"status": "error", "error": f"Unsupported target '{target}'. Use: {sorted(SAFE_APP_TARGETS.keys())}"}
    devs = [device] if device else connected_devices()
    if not devs:
        return {"status": "not_connected", "message": "No ADB device connected."}
    adb_target = devs[0]
    _, pkg_out, _ = run_adb(["-s", adb_target, "shell", "pm", "list", "packages"])
    installed = {line.replace("package:", "").strip() for line in pkg_out.splitlines() if line.startswith("package:")}
    chosen = next((p for p in candidates if p in installed), None)
    if not chosen:
        return {"status": "not_found", "device": adb_target, "target": key, "checked": candidates}
    code, _, err = run_adb(["-s", adb_target, "shell", "monkey", "-p", chosen, "-c", "android.intent.category.LAUNCHER", "1"])
    return {
        "status": "ok" if code == 0 else "error",
        "device": adb_target,
        "target": key,
        "package": chosen,
        "error": err if code != 0 else "",
    }


def reverse_geocode_location(lat: float, lon: float, lang: str = "th") -> dict[str, Any]:
    """Convert (lat, lon) into a concise Thai/English place name using free OpenStreetMap Nominatim (no API key)."""
    if not (-90.0 <= lat <= 90.0 and -180.0 <= lon <= 180.0):
        return {"status": "error", "error": "Invalid lat/lon range."}
    import urllib.parse
    import urllib.request

    params = urllib.parse.urlencode(
        {"format": "jsonv2", "lat": f"{lat:.6f}", "lon": f"{lon:.6f}", "zoom": "16", "accept-language": lang}
    )
    url = f"https://nominatim.openstreetmap.org/reverse?{params}"
    req = urllib.request.Request(
        url,
        headers={"User-Agent": "NetaVSafeLauncherMCP/1.0 (https://github.com/jetz001/NetaVluancher)"},
    )
    try:
        with urllib.request.urlopen(req, timeout=8) as resp:
            data = json.loads(resp.read().decode("utf-8"))
        addr = data.get("address") or {}
        parts = [
            addr.get("road") or addr.get("neighbourhood") or "",
            addr.get("suburb") or addr.get("village") or "",
            addr.get("city_district") or addr.get("county") or "",
            addr.get("state") or addr.get("city") or "",
        ]
        short = " · ".join([p for p in dict.fromkeys(parts) if p][:3]) or data.get("display_name", "")
        return {
            "status": "ok",
            "provider": "openstreetmap_nominatim_free",
            "lat": lat,
            "lon": lon,
            "place_text": short,
            "display_name": data.get("display_name", ""),
        }
    except Exception as exc:
        return {"status": "error", "error": str(exc)}


def check_floating_mic_status(device: str | None = None) -> dict[str, Any]:
    """Check whether com.netav.safelauncher has SYSTEM_ALERT_WINDOW allowed for the opt-in floating mic."""
    devs = [device] if device else connected_devices()
    if not devs:
        return {"status": "not_connected", "message": "No ADB device connected."}
    target = devs[0]
    code, out, err = run_adb(["-s", target, "shell", "appops", "get", LAUNCHER_PKG, "SYSTEM_ALERT_WINDOW"])
    allowed = "allow" in out.lower()
    return {
        "status": "ok" if code == 0 else "error",
        "device": target,
        "overlay_allowed": allowed,
        "raw": out,
        "error": err if code != 0 else "",
    }


def set_floating_mic_overlay(allow: bool = True, device: str | None = None) -> dict[str, Any]:
    """Grant or revoke SYSTEM_ALERT_WINDOW solely for com.netav.safelauncher (opt-in FloatingMicService)."""
    devs = [device] if device else connected_devices()
    if not devs:
        return {"status": "not_connected", "message": "No ADB device connected."}
    target = devs[0]
    mode = "allow" if allow else "ignore"
    code, out, err = run_adb(["-s", target, "shell", "appops", "set", LAUNCHER_PKG, "SYSTEM_ALERT_WINDOW", mode])
    return {
        "status": "ok" if code == 0 else "error",
        "device": target,
        "mode": mode,
        "raw": out,
        "error": err if code != 0 else "",
    }


def _wmo_weather_icon_th(code: int) -> tuple[str, str]:
    if code == 0:
        return ("☀️", "แดดออก")
    if code in (1, 2, 3):
        return ("⛅", "มีเมฆบางส่วน")
    if code in (45, 48):
        return ("🌫️", "มีหมอก")
    if code in (51, 53, 55, 61, 63, 65, 80, 81, 82):
        return ("🌧️", "มีฝน")
    if code in (95, 96, 99):
        return ("⛈️", "พายุฝนฟ้าคะนอง")
    return ("🌤️", "อากาศปกติ")


def get_weather_forecast(lat: float, lon: float) -> dict[str, Any]:
    """Fetch current weather and next 3h rain probability via free Open-Meteo (no API key)."""
    if not (-90.0 <= lat <= 90.0 and -180.0 <= lon <= 180.0):
        return {"status": "error", "error": "Invalid lat/lon range."}
    import urllib.parse
    import urllib.request

    params = urllib.parse.urlencode(
        {
            "latitude": f"{lat:.5f}",
            "longitude": f"{lon:.5f}",
            "current": "temperature_2m,precipitation,weather_code",
            "hourly": "precipitation_probability",
            "forecast_hours": "3",
            "timezone": "auto",
        }
    )
    url = f"https://api.open-meteo.com/v1/forecast?{params}"
    try:
        with urllib.request.urlopen(url, timeout=8) as resp:
            data = json.loads(resp.read().decode("utf-8"))
        cur = data.get("current") or {}
        temp_c = cur.get("temperature_2m")
        wcode = int(cur.get("weather_code", 0) or 0)
        icon, desc = _wmo_weather_icon_th(wcode)
        probs = (data.get("hourly") or {}).get("precipitation_probability") or []
        max_rain_prob = max((int(p) for p in probs if p is not None), default=0)
        return {
            "status": "ok",
            "provider": "open_meteo_free",
            "lat": lat,
            "lon": lon,
            "temperature_c": temp_c,
            "weather_code": wcode,
            "icon": icon,
            "summary_th": desc,
            "rain_prob_3h_pct": max_rain_prob,
            "badge": f"{round(temp_c)}°C {icon}" if temp_c is not None else icon,
        }
    except Exception as exc:
        return {"status": "error", "error": str(exc)}


def run_full_vehicle_check(device: str | None = None) -> dict[str, Any]:
    return {
        "connected_devices": connected_devices(),
        "display": check_headunit_display(device),
        "gps": check_gps_status(device),
        "apps": check_installed_apps(device),
        "launcher_health": check_launcher_health(device),
    }


TOOLS = [
    {
        "name": "check_headunit_display",
        "description": "Read-only ADB check for Neta V Android version, ABI, screen size, and DPI.",
        "inputSchema": {
            "type": "object",
            "properties": {"device": {"type": "string", "description": "Optional ADB serial or IP:port"}},
        },
    },
    {
        "name": "check_gps_status",
        "description": "Read-only ADB check via dumpsys location to see whether GPS_PROVIDER works on the head unit.",
        "inputSchema": {
            "type": "object",
            "properties": {"device": {"type": "string", "description": "Optional ADB serial or IP:port"}},
        },
    },
    {
        "name": "check_installed_apps",
        "description": "List installed companion apps (Maps, Android Auto, CarPlay, Car Scanner) and NetaV Launcher.",
        "inputSchema": {
            "type": "object",
            "properties": {"device": {"type": "string", "description": "Optional ADB serial or IP:port"}},
        },
    },
    {
        "name": "check_launcher_health",
        "description": "Inspect ADB crash buffer and NetaV Launcher local log for fatal exceptions.",
        "inputSchema": {
            "type": "object",
            "properties": {"device": {"type": "string", "description": "Optional ADB serial or IP:port"}},
        },
    },
    {
        "name": "evaluate_battery_health",
        "description": "Evaluate real 12V aux voltage, HV SOH%, cell delta mV, BCU latency ms, and 112-cell LFP voltages.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "aux_12v_voltage": {"type": "number"},
                "is_ready_or_charging": {"type": "boolean"},
                "hv_soh_percent": {"type": "number"},
                "hv_delta_mv": {"type": "integer"},
                "bcu_latency_ms": {"type": "integer"},
                "cell_voltages": {"type": "array", "items": {"type": "number"}},
            },
        },
    },
    {
        "name": "calculate_ev_efficiency",
        "description": "Calculate EV energy usage (kWh/km, km/kWh, kWh/100km, Wh/km) and electricity cost (THB/km).",
        "inputSchema": {
            "type": "object",
            "required": ["soc_start_percent", "soc_end_percent", "distance_km"],
            "properties": {
                "soc_start_percent": {"type": "number"},
                "soc_end_percent": {"type": "number"},
                "distance_km": {"type": "number"},
                "battery_capacity_kwh": {"type": "number", "default": 38.5},
                "baht_per_kwh": {"type": "number", "default": 4.5},
            },
        },
    },
    {
        "name": "media_control",
        "description": "Send safe standard Android media/volume keyevent (play_pause, next, previous, vol_up, vol_down, mute). Never writes CAN/ECU.",
        "inputSchema": {
            "type": "object",
            "required": ["action"],
            "properties": {
                "action": {"type": "string", "enum": ["play_pause", "next", "previous", "vol_up", "vol_down", "mute"]},
                "device": {"type": "string", "description": "Optional ADB serial or IP:port"},
            },
        },
    },
    {
        "name": "open_car_app",
        "description": "Launch an allowlisted app on the Neta V head unit (radio, music, youtube, hur, android_auto, settings).",
        "inputSchema": {
            "type": "object",
            "required": ["target"],
            "properties": {
                "target": {"type": "string", "enum": ["radio", "music", "youtube", "hur", "android_auto", "settings"]},
                "device": {"type": "string", "description": "Optional ADB serial or IP:port"},
            },
        },
    },
    {
        "name": "reverse_geocode_location",
        "description": "Convert real GPS (lat, lon) into a concise Thai place name using free OpenStreetMap Nominatim (no API key needed).",
        "inputSchema": {
            "type": "object",
            "required": ["lat", "lon"],
            "properties": {
                "lat": {"type": "number"},
                "lon": {"type": "number"},
                "lang": {"type": "string", "default": "th"},
            },
        },
    },
    {
        "name": "check_floating_mic_status",
        "description": "Check whether NetaV Launcher has SYSTEM_ALERT_WINDOW permission for the opt-in floating mic.",
        "inputSchema": {
            "type": "object",
            "properties": {"device": {"type": "string", "description": "Optional ADB serial or IP:port"}},
        },
    },
    {
        "name": "set_floating_mic_overlay",
        "description": "Grant (allow) or revoke (ignore) SYSTEM_ALERT_WINDOW solely for com.netav.safelauncher floating mic.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "allow": {"type": "boolean", "default": True},
                "device": {"type": "string", "description": "Optional ADB serial or IP:port"},
            },
        },
    },
    {
        "name": "get_weather_forecast",
        "description": "Get live temperature and next 3-hour rain probability via free Open-Meteo API (no API key needed).",
        "inputSchema": {
            "type": "object",
            "required": ["lat", "lon"],
            "properties": {
                "lat": {"type": "number"},
                "lon": {"type": "number"},
            },
        },
    },
    {
        "name": "get_live_gps_fix",
        "description": "Read the live VK-162 GPS coordinates (lat, lon, speed_kmh, bearing_deg, accuracy_m) from the connected Neta V head unit (Read-Only).",
        "inputSchema": {
            "type": "object",
            "properties": {"device": {"type": "string", "description": "Optional ADB serial or IP:port"}},
        },
    },
    {
        "name": "run_full_vehicle_check",
        "description": "Run all read-only ADB diagnostic checks (display, GPS, apps, launcher health) at once.",
        "inputSchema": {
            "type": "object",
            "properties": {"device": {"type": "string", "description": "Optional ADB serial or IP:port"}},
        },
    },
]

DISPATCH = {
    "check_headunit_display": check_headunit_display,
    "check_gps_status": check_gps_status,
    "check_installed_apps": check_installed_apps,
    "check_launcher_health": check_launcher_health,
    "evaluate_battery_health": evaluate_battery_health,
    "calculate_ev_efficiency": calculate_ev_efficiency,
    "media_control": media_control,
    "open_car_app": open_car_app,
    "reverse_geocode_location": reverse_geocode_location,
    "get_weather_forecast": get_weather_forecast,
    "check_floating_mic_status": check_floating_mic_status,
    "set_floating_mic_overlay": set_floating_mic_overlay,
    "get_live_gps_fix": get_live_gps_fix,
    "run_full_vehicle_check": run_full_vehicle_check,
}


def handle_request(req: dict[str, Any]) -> dict[str, Any] | None:
    method = req.get("method")
    req_id = req.get("id")
    params = req.get("params") or {}

    if method == "notifications/initialized":
        return None
    if method == "initialize":
        return {
            "jsonrpc": "2.0",
            "id": req_id,
            "result": {
                "protocolVersion": PROTOCOL_VERSION,
                "capabilities": {"tools": {}},
                "serverInfo": {"name": SERVER_NAME, "version": SERVER_VERSION},
            },
        }
    if method == "tools/list":
        return {"jsonrpc": "2.0", "id": req_id, "result": {"tools": TOOLS}}
    if method == "tools/call":
        name = params.get("name")
        args = params.get("arguments") or {}
        fn = DISPATCH.get(name)
        if not fn:
            return {
                "jsonrpc": "2.0",
                "id": req_id,
                "error": {"code": -32601, "message": f"Unknown tool: {name}"},
            }
        try:
            payload = fn(**args)
            return {
                "jsonrpc": "2.0",
                "id": req_id,
                "result": {"content": [{"type": "text", "text": json.dumps(payload, ensure_ascii=False, indent=2)}]},
            }
        except Exception as exc:
            return {
                "jsonrpc": "2.0",
                "id": req_id,
                "result": {
                    "isError": True,
                    "content": [{"type": "text", "text": f"Tool error: {exc}"}],
                },
            }
    if req_id is None:
        return None
    return {
        "jsonrpc": "2.0",
        "id": req_id,
        "error": {"code": -32601, "message": f"Method not found: {method}"},
    }


def main() -> None:
    for line in sys.stdin:
        line = line.strip()
        if not line:
            continue
        try:
            req = json.loads(line)
        except json.JSONDecodeError:
            continue
        resp = handle_request(req)
        if resp is not None:
            sys.stdout.write(json.dumps(resp, ensure_ascii=False) + "\n")
            sys.stdout.flush()


if __name__ == "__main__":
    main()
