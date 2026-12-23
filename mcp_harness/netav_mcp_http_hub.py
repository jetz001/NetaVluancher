#!/usr/bin/env python3
"""
NetaV Read-Only HTTP MCP Hub (Pure Python stdlib)

Matches the JSON contract used by NetaV Launcher's McpHubClient.kt:
  POST /   -> {"prompt": "...", "model": "...", "source": "netav-launcher", "mode": "read_only"}
  Reply    -> {"reply": "...", "tool": "...", "data": {...}}

Security:
  - Read-only diagnostics only (never sends CAN/ECU write commands).
  - Zero hardcoded secrets; optionally reads Bearer token from NETAV_HUB_TOKEN env var.
  - Default host 0.0.0.0, port 8765 (configurable via --host / --port / NETAV_HUB_PORT).
"""

from __future__ import annotations

import argparse
import json
import os
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Any

import llm_fallback
import netav_mcp_server as srv

DEFAULT_HOST = "0.0.0.0"
DEFAULT_PORT = int(os.environ.get("NETAV_HUB_PORT", "8765"))
DEFAULT_DEVICE = os.environ.get("NETAV_ADB_DEVICE") or None


def _summarize_display(data: dict[str, Any]) -> str:
    if data.get("status") != "ok":
        return data.get("message", "ยังไม่พบจอรถที่เชื่อมต่อ ADB")
    return (
        f"จอ Neta V: Android {data.get('android_release')} (API {data.get('sdk')}), "
        f"{data.get('wm_size')}, {data.get('wm_density')}, ABI {data.get('cpu_abi')}"
    )


def _summarize_gps(data: dict[str, Any]) -> str:
    if data.get("status") == "not_connected":
        return data.get("message", "ยังไม่พบจอรถที่เชื่อมต่อ ADB")
    verdict = data.get("verdict")
    if verdict == "ready":
        return f"GPS พร้อมใช้งาน: พิกัดล่าสุด {data.get('last_gps_lat_lon')}"
    if verdict == "provider_present_waiting_fix":
        return "พบ GPS provider แต่ยังไม่มีพิกัด (อาจไม่มีเสา GPS หรือยังจับดาวเทียมไม่ได้)"
    return "ไม่พบ GPS provider ที่ใช้งานได้ แนะนำใช้ HUR (gb.xxy.hr) หรือ BT/USB GPS แยก"


def _summarize_apps(data: dict[str, Any]) -> str:
    if data.get("status") != "ok":
        return data.get("message", "ยังไม่พบจอรถที่เชื่อมต่อ ADB")
    apps = data.get("companion_apps") or {}
    parts = [f"NetaV Launcher: {'ติดตั้งแล้ว' if data.get('netav_launcher_installed') else 'ยังไม่พบ'}"]
    for group, pkgs in apps.items():
        if pkgs:
            parts.append(f"{group}: {', '.join(pkgs)}")
    return " | ".join(parts)


def _summarize_health(data: dict[str, Any]) -> str:
    if data.get("status") == "not_connected":
        return data.get("message", "ยังไม่พบจอรถที่เชื่อมต่อ ADB")
    if data.get("launcher_crash_detected"):
        return "พบ Crash ของ NetaV Launcher ใน logcat — กรุณาตรวจสอบ LOG"
    return "สุขภาพแอปปกติ: ไม่พบ Crash ของ NetaV Launcher"


def route_prompt(prompt: str, device: str | None = None) -> tuple[str, str, dict[str, Any]]:
    """Route a Thai/English read-only voice or text prompt to the matching MCP tool."""
    text = (prompt or "").strip().lower()
    target = device or DEFAULT_DEVICE

    if any(k in text for k in ("อยู่ที่ไหน", "ที่อยู่", "ตำแหน่ง", "สถานที่", "where am i", "address")):
        gps = srv.check_gps_status(target)
        coords = gps.get("last_gps_lat_lon")
        if coords and len(coords) == 2:
            geo = srv.reverse_geocode_location(coords[0], coords[1])
            if geo.get("status") == "ok" and geo.get("place_text"):
                return ("reverse_geocode_location", f"ตำแหน่งปัจจุบัน: {geo['place_text']}", {"gps": gps, "geo": geo})
            return ("check_gps_status", f"พิกัดปัจจุบัน: {coords[0]:.5f}, {coords[1]:.5f}", gps)
        return ("check_gps_status", "ไม่สามารถใช้งาน GPS", gps)

    if any(k in text for k in ("gps", "จีพีเอส", "พิกัด", "ดาวเทียม", "location")):
        data = srv.check_gps_status(target)
        return ("check_gps_status", _summarize_gps(data), data)

    if any(k in text for k in ("จอ", "display", "ความละเอียด", "android", "สเปค", "dpi", "size")):
        data = srv.check_headunit_display(target)
        return ("check_headunit_display", _summarize_display(data), data)

    if any(k in text for k in ("แอร์", "hvac", "อุณหภูมิ", "พัดลม", "climate")):
        return (
            "hvac_info",
            "การปรับแอร์ผ่าน MCP รอเก็บตำแหน่งปุ่มแถบแอร์จริง (160px) ด้วย uiautomator dump ในรอบต่อรถครับ (ไม่เขียน CAN/ECU)",
            {"status": "pending_ui_map", "bar_height_px": 160},
        )

    if any(k in text for k in ("เพลงถัดไป", "เลื่อนเพลง", "next track", "next song")):
        data = srv.media_control("next", target)
        return ("media_control", "ข้ามไปเพลงถัดไปแล้วครับ" if data.get("status") == "ok" else data.get("message", "ส่งคำสั่งไม่ได้"), data)

    if any(k in text for k in ("เพลงก่อนหน้า", "ย้อนเพลง", "prev song", "previous")):
        data = srv.media_control("previous", target)
        return ("media_control", "ย้อนกลับเพลงก่อนหน้าแล้วครับ" if data.get("status") == "ok" else data.get("message", "ส่งคำสั่งไม่ได้"), data)

    if any(k in text for k in ("หยุดเพลง", "เล่นเพลง", "play", "pause")):
        data = srv.media_control("play_pause", target)
        return ("media_control", "สลับเล่น/หยุดเพลงแล้วครับ" if data.get("status") == "ok" else data.get("message", "ส่งคำสั่งไม่ได้"), data)

    if any(k in text for k in ("เพิ่มเสียง", "ดังขึ้น", "volume up", "vol up")):
        data = srv.media_control("vol_up", target)
        return ("media_control", "เพิ่มเสียงแล้วครับ" if data.get("status") == "ok" else data.get("message", "ส่งคำสั่งไม่ได้"), data)

    if any(k in text for k in ("ลดเสียง", "เบาเสียง", "volume down", "vol down")):
        data = srv.media_control("vol_down", target)
        return ("media_control", "ลดเสียงแล้วครับ" if data.get("status") == "ok" else data.get("message", "ส่งคำสั่งไม่ได้"), data)

    if any(k in text for k in ("วิทยุ", "radio")):
        data = srv.open_car_app("radio", target)
        return ("open_car_app", "เปิดวิทยุ/เครื่องเล่นรถแล้วครับ" if data.get("status") == "ok" else data.get("message", "ยังไม่พบแอปวิทยุ"), data)

    if any(k in text for k in ("crash", "แครช", "log", "ล็อก", "พัง", "สุขภาพแอป", "health")):
        data = srv.check_launcher_health(target)
        return ("check_launcher_health", _summarize_health(data), data)

    if any(k in text for k in ("แอป", "app", "android auto", "carplay", "maps", "hur", "obd")):
        data = srv.check_installed_apps(target)
        return ("check_installed_apps", _summarize_apps(data), data)

    data = srv.run_full_vehicle_check(target)
    summary = (
        f"{_summarize_display(data['display'])} || "
        f"{_summarize_gps(data['gps'])} || "
        f"{_summarize_health(data['launcher_health'])}"
    )
    return ("run_full_vehicle_check", summary, data)


def make_handler(token: str | None, device: str | None):
    class HubHandler(BaseHTTPRequestHandler):
        def _send_json(self, code: int, payload: dict[str, Any]) -> None:
            raw = json.dumps(payload, ensure_ascii=False).encode("utf-8")
            self.send_response(code)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(raw)))
            self.end_headers()
            self.wfile.write(raw)

        def _authorized(self) -> bool:
            if not token:
                return True
            auth = self.headers.get("Authorization", "")
            return auth == f"Bearer {token}"

        def do_GET(self) -> None:
            if self.path == "/health":
                self._send_json(
                    200,
                    {
                        "status": "ok",
                        "server": srv.SERVER_NAME,
                        "mode": "read_only",
                        "adb_path": srv.find_adb(),
                        "connected_devices": srv.connected_devices(),
                    },
                )
                return
            if self.path == "/tools":
                self._send_json(200, {"tools": [t["name"] for t in srv.TOOLS]})
                return
            self._send_json(404, {"error": "not_found"})

        def do_POST(self) -> None:
            if not self._authorized():
                self._send_json(401, {"error": "unauthorized", "message": "Invalid or missing Bearer token"})
                return
            try:
                length = int(self.headers.get("Content-Length", "0"))
                raw = self.rfile.read(length) if length > 0 else b"{}"
                body = json.loads(raw.decode("utf-8"))
            except Exception as exc:
                self._send_json(400, {"error": "invalid_json", "message": str(exc)})
                return

            if self.path == "/voice":
                audio_b64 = str(body.get("audio_base64", "")).strip()
                mime_type = str(body.get("mime_type", "audio/mp4")).strip() or "audio/mp4"
                gem_key = os.environ.get("GEMINI_API_KEY", "").strip()
                gem_model = os.environ.get("GEMINI_MODEL", llm_fallback.DEFAULT_GEMINI_MODEL).strip()
                if not audio_b64:
                    self._send_json(400, {"error": "missing_audio", "message": "audio_base64 is required"})
                    return
                if not gem_key:
                    self._send_json(
                        200,
                        {
                            "status": "ok",
                            "mode": "read_only",
                            "provider": "local_audio_stub",
                            "tool": "voice_received",
                            "reply": f"รับเสียงแล้ว ({len(audio_b64)} bytes b64) — กรุณาตั้งค่า GEMINI_API_KEY บน Hub เพื่อถอดเสียงภาษาไทย",
                            "data": {"mime_type": mime_type, "b64_length": len(audio_b64)},
                        },
                    )
                    return
                try:
                    result = llm_fallback.call_gemini_audio(audio_b64, mime_type, gem_key, model=gem_model)
                    self._send_json(
                        200,
                        {
                            "status": "ok",
                            "mode": "read_only",
                            "provider": result["provider"],
                            "tool": result["tool"],
                            "reply": result["reply"],
                            "data": result["data"],
                        },
                    )
                except Exception as exc:
                    self._send_json(502, {"error": "voice_api_failed", "message": str(exc)})
                return

            prompt = str(body.get("prompt", ""))
            model = str(body.get("model", "")).strip() or None
            result = llm_fallback.resolve_with_fallback(
                prompt=prompt,
                mcp_tools=srv.TOOLS,
                dispatch=srv.DISPATCH,
                local_router_fn=route_prompt,
                device=device,
                requested_model=model,
            )
            self._send_json(
                200,
                {
                    "status": "ok",
                    "mode": "read_only",
                    "provider": result["provider"],
                    "tool": result["tool"],
                    "reply": result["reply"],
                    "data": result["data"],
                    "fallback_trace": result.get("fallback_trace", []),
                },
            )

        def log_message(self, fmt: str, *args: Any) -> None:
            print(f"[netav-mcp-hub] {self.address_string()} - {fmt % args}")

    return HubHandler


def main() -> None:
    parser = argparse.ArgumentParser(description="NetaV Read-Only HTTP MCP Hub")
    parser.add_argument("--host", default=DEFAULT_HOST)
    parser.add_argument("--port", type=int, default=DEFAULT_PORT)
    parser.add_argument("--device", default=DEFAULT_DEVICE, help="Optional ADB serial or IP:port")
    args = parser.parse_args()

    token = os.environ.get("NETAV_HUB_TOKEN") or None
    server = ThreadingHTTPServer((args.host, args.port), make_handler(token=token, device=args.device))
    auth_mode = "Bearer token (NETAV_HUB_TOKEN)" if token else "No token (LAN read-only)"
    print(f"NetaV HTTP MCP Hub listening on http://{args.host}:{args.port} [{auth_mode}]")
    print(f"ADB detected: {srv.find_adb() or 'NOT FOUND'}")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nShutting down.")
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
