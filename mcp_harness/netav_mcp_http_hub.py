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
import base64
import json
import os
import pathlib
import re
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Any, Callable

import llm_fallback
import netav_mcp_server as srv

DEFAULT_HOST = "0.0.0.0"
DEFAULT_PORT = int(os.environ.get("NETAV_HUB_PORT", "8765"))
DEFAULT_DEVICE = os.environ.get("NETAV_ADB_DEVICE") or None
MAX_TTS_CHARS = 200


def _clean_text_for_tts(text: str, max_chars: int = MAX_TTS_CHARS) -> str:
    """Strip markdown/symbols/URLs and clamp length for short driving-safe Thai TTS."""
    s = re.sub(r"https?://\S+", "", text or "")
    s = re.sub(r"[*_`#\[\]|]+", " ", s)
    s = re.sub(r"\s+", " ", s).strip()
    if len(s) > max_chars:
        s = s[:max_chars].rsplit(" ", 1)[0] or s[:max_chars]
    return s


def synthesize_tts_mp3(
    text: str,
    lang: str = "th",
    fetch_fn: Callable[[str], bytes] | None = None,
) -> tuple[bytes | None, str]:
    """Synthesize a short MP3 reply off-device using lightweight HTTP TTS (zero local model on head unit)."""
    cleaned = _clean_text_for_tts(text)
    if not cleaned:
        return (None, "empty_text")
    safe_lang = "th" if lang.lower().startswith("th") else "en"
    params = urllib.parse.urlencode(
        {"ie": "UTF-8", "tl": safe_lang, "client": "tw-ob", "q": cleaned}
    )
    url = f"https://translate.google.com/translate_tts?{params}"

    def _default_fetch(target_url: str) -> bytes:
        req = urllib.request.Request(target_url, headers={"User-Agent": "Mozilla/5.0"})
        with urllib.request.urlopen(req, timeout=8) as resp:
            return resp.read()

    try:
        audio_bytes = (fetch_fn or _default_fetch)(url)
        if not audio_bytes:
            return (None, "empty_audio")
        return (audio_bytes, "hub_tts_google_translate")
    except Exception as exc:
        return (None, str(exc))


def _maybe_attach_tts(payload: dict[str, Any], body: dict[str, Any], reply_text: str) -> None:
    if not body.get("want_tts"):
        return
    audio_bytes, source = synthesize_tts_mp3(reply_text, lang=str(body.get("language", "th")))
    if audio_bytes:
        payload["tts_base64"] = base64.b64encode(audio_bytes).decode("ascii")
        payload["tts_mime"] = "audio/mpeg"
        payload["tts_provider"] = source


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

    if any(k in text for k in ("ฝนจะตก", "ฝน", "อากาศ", "อุณหภูมิ", "weather", "rain")):
        gps = srv.check_gps_status(target)
        coords = gps.get("last_gps_lat_lon")
        if coords and len(coords) == 2:
            wx = srv.get_weather_forecast(coords[0], coords[1])
            if wx.get("status") == "ok":
                reply = (
                    f"อากาศตอนนี้ {wx.get('badge')} ({wx.get('summary_th')}) "
                    f"• โอกาสฝน 3 ชม.ข้างหน้า {wx.get('rain_prob_3h_pct')}%"
                )
                return ("get_weather_forecast", reply, {"gps": gps, "weather": wx})
            return ("get_weather_forecast", f"ดึงสภาพอากาศไม่ได้: {wx.get('error')}", wx)
        return ("check_gps_status", "ไม่สามารถใช้งาน GPS — ต้องมีพิกัดก่อนเช็คฝนครับ", gps)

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
            if self.path == "/":
                backup_root = pathlib.Path(__file__).resolve().parent.parent / "backups"
                backup_count = sum(1 for p in backup_root.rglob("*") if p.is_file()) if backup_root.exists() else 0
                devs = srv.connected_devices()
                html = (
                    "<!doctype html><html lang='th'><head><meta charset='utf-8'>"
                    "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                    "<title>NetaV MCP Hub</title>"
                    "<style>body{background:#0b0e11;color:#e6edf3;font-family:sans-serif;padding:24px;line-height:1.6}"
                    ".card{background:#141920;border:1px solid #26303d;border-radius:12px;padding:18px;max-width:520px}"
                    "a{color:#58a6ff}code{background:#1f2733;padding:2px 6px;border-radius:4px}</style></head><body>"
                    "<div class='card'><h2>NetaV MCP Hub (Read-Only)</h2>"
                    f"<p>สถานะ: <b>ONLINE</b> • ADB Devices: <code>{len(devs)}</code> • Backups: <code>{backup_count}</code> ไฟล์</p>"
                    "<p>Endpoints: <code>/health</code> <code>/tools</code> <code>/voice</code> <code>/tts</code> <code>/backup</code></p>"
                    "<p>Google Drive (เปิดผ่าน Brave ไม่ต้องลง GMS): "
                    "<a href='https://drive.google.com' target='_blank'>drive.google.com</a></p>"
                    "</div></body></html>"
                ).encode("utf-8")
                self.send_response(200)
                self.send_header("Content-Type", "text/html; charset=utf-8")
                self.send_header("Content-Length", str(len(html)))
                self.end_headers()
                self.wfile.write(html)
                return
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

            if self.path == "/tts":
                text = str(body.get("text", "")).strip()
                lang = str(body.get("language", "th")).strip() or "th"
                if not text:
                    self._send_json(400, {"error": "missing_text", "message": "text field is required"})
                    return
                audio_bytes, source = synthesize_tts_mp3(text, lang=lang)
                if not audio_bytes:
                    self._send_json(502, {"error": "tts_failed", "message": source})
                    return
                self._send_json(
                    200,
                    {
                        "status": "ok",
                        "provider": source,
                        "mime_type": "audio/mpeg",
                        "audio_base64": base64.b64encode(audio_bytes).decode("ascii"),
                        "bytes": len(audio_bytes),
                    },
                )
                return

            if self.path == "/backup":
                import datetime

                raw_name = str(body.get("filename", "netav_backup.json")).strip()
                safe_name = re.sub(r"[^a-zA-Z0-9._-]", "_", pathlib.Path(raw_name).name) or "netav_backup.json"
                content = body.get("content")
                if content is None:
                    self._send_json(400, {"error": "missing_content", "message": "content field is required"})
                    return
                text_data = content if isinstance(content, str) else json.dumps(content, ensure_ascii=False, indent=2)
                if len(text_data.encode("utf-8")) > 5 * 1024 * 1024:
                    self._send_json(413, {"error": "payload_too_large", "message": "Max backup size is 5 MB"})
                    return
                day_dir = pathlib.Path(__file__).resolve().parent.parent / "backups" / datetime.date.today().isoformat()
                day_dir.mkdir(parents=True, exist_ok=True)
                out_path = day_dir / safe_name
                out_path.write_text(text_data, encoding="utf-8")
                self._send_json(
                    200,
                    {
                        "status": "ok",
                        "saved_to": str(out_path),
                        "bytes": len(text_data.encode("utf-8")),
                        "reply": f"สำรองข้อมูลสำเร็จ: {safe_name}",
                    },
                )
                return

            if self.path == "/voice":
                audio_b64 = str(body.get("audio_base64", "")).strip()
                mime_type = str(body.get("mime_type", "audio/mp4")).strip() or "audio/mp4"
                gem_keys = [
                    k.strip()
                    for k in (os.environ.get("GEMINI_API_KEYS") or os.environ.get("GEMINI_API_KEY", "")).split(",")
                    if k.strip()
                ]
                gem_models_env = os.environ.get("GEMINI_MODELS", "").strip()
                gem_models = (
                    [m.strip() for m in gem_models_env.split(",") if m.strip()]
                    if gem_models_env
                    else [os.environ.get("GEMINI_MODEL", llm_fallback.DEFAULT_GEMINI_MODEL).strip(), *llm_fallback.DEFAULT_GEMINI_AUDIO_MODELS]
                )
                # Deduplicate preserving order
                gem_models = list(dict.fromkeys([m for m in gem_models if m]))
                nv_key = os.environ.get("NVIDIA_API_KEY", "").strip()
                if not audio_b64:
                    self._send_json(400, {"error": "missing_audio", "message": "audio_base64 is required"})
                    return
                if not gem_keys and not nv_key:
                    resp_payload: dict[str, Any] = {
                        "status": "ok",
                        "mode": "read_only",
                        "provider": "local_audio_stub",
                        "tool": "voice_received",
                        "reply": f"รับเสียงแล้ว ({len(audio_b64)} bytes b64) — กรุณาตั้งค่า GEMINI_API_KEYS หรือ NVIDIA_API_KEY บน Hub",
                        "data": {"mime_type": mime_type, "b64_length": len(audio_b64)},
                    }
                    _maybe_attach_tts(resp_payload, body, resp_payload["reply"])
                    self._send_json(200, resp_payload)
                    return
                try:
                    result = llm_fallback.run_voice_agent(
                        audio_b64,
                        mime_type,
                        mcp_tools=srv.TOOLS,
                        dispatch=srv.DISPATCH,
                        local_router_fn=route_prompt,
                        device=getattr(self.server, "adb_device", DEFAULT_DEVICE),
                        gemini_keys=gem_keys,
                        gemini_models=gem_models,
                        nvidia_api_key=nv_key,
                    )
                    resp_payload = {
                        "status": "ok",
                        "mode": "read_only",
                        "provider": result["provider"],
                        "tool": result["tool"],
                        "reply": result["reply"],
                        "data": result["data"],
                    }
                    _maybe_attach_tts(resp_payload, body, result["reply"])
                    self._send_json(200, resp_payload)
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
            resp_payload = {
                "status": "ok",
                "mode": "read_only",
                "provider": result["provider"],
                "tool": result["tool"],
                "reply": result["reply"],
                "data": result["data"],
                "fallback_trace": result.get("fallback_trace", []),
            }
            _maybe_attach_tts(resp_payload, body, result["reply"])
            self._send_json(200, resp_payload)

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
