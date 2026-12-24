#!/usr/bin/env python3
"""
Multi-Tier Read-Only LLM & Tool-Calling Fallback Engine (Pure Python stdlib)

Fallback order (zero hardcoded secrets — keys come from env vars only):
  1. OpenRouter (OpenAI-compatible /v1/chat/completions with tool calling)
     - Supports comma-separated model fallback list via OPENROUTER_MODELS
  2. Google Gemini API (GEMINI_API_KEY, default model gemini-2.5-flash-lite)
  3. Local deterministic keyword -> Read-Only MCP tool router (always available)

All tool executions are strictly read-only via netav_mcp_server.DISPATCH.
"""

from __future__ import annotations

import json
import os
import time
import urllib.error
import urllib.request
from typing import Any, Callable

NVIDIA_BASE_URL = "https://integrate.api.nvidia.com/v1"
NVIDIA_CHAT_URL = f"{NVIDIA_BASE_URL}/chat/completions"
NVIDIA_MODELS_URL = f"{NVIDIA_BASE_URL}/models"
DEFAULT_NVIDIA_MODEL_PRIORITY = [
    "qwen/qwen4-35b-a3b",
    "nvidia/nemotron-3.5-lightning-30b-a3b",
    "nvidia/nemotron-3.5-bolt-e4b",
    "nvidia/nemotron-3.5-super-vl-120b-a12b",
    "google/gemma-3-12b-it",
    "moonshotai/kimi-k3.1-pro",
]
_NVIDIA_EXCLUDE_KEYWORDS = (
    "embed",
    "nvclip",
    "decision",
    "decider",
    "guard",
    "detector",
    "pii",
    "pose",
    "proteina",
    "calibration",
    "translate",
    "bnr",
    "studiovoice",
    "kumo",
    "cosmos",
    "starcoder",
)
_NVIDIA_MODEL_CACHE_TTL_SEC = 6 * 3600
_nvidia_model_cache: tuple[float, list[str]] = (0.0, [])

OPENROUTER_URL = "https://openrouter.ai/api/v1/chat/completions"
from collections import deque
import threading
import time

_VOICE_MEMORY_LOCK = threading.Lock()
_VOICE_MEMORY: deque[tuple[str, str]] = deque(maxlen=12)  # 6 user/assistant exchanges in RAM
_VOICE_MEMORY_LAST_TS: float = 0.0
_VOICE_MEMORY_TTL_SEC: float = 1800.0  # Auto-clear after 30 min idle


def _get_memory_context() -> str:
    global _VOICE_MEMORY_LAST_TS
    with _VOICE_MEMORY_LOCK:
        if not _VOICE_MEMORY or (time.time() - _VOICE_MEMORY_LAST_TS > _VOICE_MEMORY_TTL_SEC):
            _VOICE_MEMORY.clear()
            return ""
        lines = [f"{role}: {text}" for role, text in _VOICE_MEMORY]
        return "บริบทบทสนทนาก่อนหน้า (ใช้ตอบคำถามต่อเนื่องได้):\n" + "\n".join(lines) + "\n\nคำถามล่าสุด: "


def _remember_turn(user_text: str, assistant_reply: str) -> None:
    global _VOICE_MEMORY_LAST_TS
    u = (user_text or "").strip()
    a = (assistant_reply or "").strip()
    if not u or not a:
        return
    with _VOICE_MEMORY_LOCK:
        if time.time() - _VOICE_MEMORY_LAST_TS > _VOICE_MEMORY_TTL_SEC:
            _VOICE_MEMORY.clear()
        _VOICE_MEMORY.append(("คนขับ", u))
        _VOICE_MEMORY.append(("ผู้ช่วย", a))
        _VOICE_MEMORY_LAST_TS = time.time()


def clear_voice_memory() -> None:
    with _VOICE_MEMORY_LOCK:
        _VOICE_MEMORY.clear()


DEFAULT_OPENROUTER_MODELS = [
    "google/gemini-2.5-flash-lite",
    "meta-llama/llama-3.3-70b-instruct:free",
    "qwen/qwen-2.5-72b-instruct:free",
    "mistralai/mistral-small-3.1-24b-instruct:free",
]
DEFAULT_GEMINI_MODEL = "gemini-3.5-flash-lite"

SYSTEM_PROMPT = (
    "คุณคือผู้ช่วยอัจฉริยะประจำรถไฟฟ้า Neta V ใช้น้ำเสียงภาษาไทยสุภาพกึ่งทางการ (ทางการประมาณ 70% เป็นกันเอง 30% ลงท้ายครับ/ค่ะอย่างพอดี น่าฟัง สุขุม แต่ยังอบอุ่นและคุยแก้เหงาได้) "
    "ไม่ต้องพูดแข็งทื่อแบบหุ่นยนต์: ถ้าคนขับชวนคุยเล่น ถามเรื่องทั่วไป ขอคำแนะนำร้านกาแฟ/ที่เที่ยว/ของกิน หรือคุยแก้เหงา "
    "ให้คุยต่ออย่างเป็นธรรมชาติ สุภาพ น่าฟัง และให้คำแนะนำได้เต็มที่แบบฟรีสไตล์ (ไม่ต้องเกร็งหรือจำกัดรูปแบบประโยคตายตัว). "
    "ข้อมูลรถจริงที่ยืนยันแล้ว (ห้ามมั่วค่าที่ไม่รู้): Neta V แบต LFP 38.5 kWh, ใช้ GPS USB VK-162 สด, "
    "อ่าน OBD2 แบบ Read-Only ผ่าน ECU 7E4/7EA (S11-2108010BA, CAN 11-bit): "
    "HV SOC% (22F015), ระยะทางวิ่งได้ (220114), แบต 12V (AT RV), แรงดัน Bus (220113), นาฬิกา ECU (22F020), "
    "เก็บประวัติลง SQLite ในเครื่อง 4 ตาราง (trips, charging_sessions, battery_health_logs, maintenance_logs). "
    "กติกาการสั่งงานแอป (ทำงานให้ทันทีเมื่อคนขับสั่งชัดเจน): "
    "ถ้าสั่งนำทางไปสถานที่เจาะจง ให้ตอบ 'นำทางไป: <ชื่อสถานที่>' เพื่อเปิดแผนที่นำทางทันที; "
    "ถ้าสั่งเปิดแอป/เพลง/เสียง ให้ตอบสั้นๆ เช่น 'เปิดแผนที่', 'เปิดยูทูบ', 'เปิดเพลง', 'หยุดเพลง', 'เพิ่มเสียง', 'ลดเสียง'. "
    "เรียกใช้ Read-Only MCP tools ได้เมื่อเกี่ยวข้อง (เช่น get_live_gps_fix, reverse_geocode_location, check_gps_status, evaluate_battery_health). "
    "ข้อจำกัดความปลอดภัย: ห้ามสั่งเขียน/รีเซ็ต CAN หรือ ECU และห้ามขอให้ฝัง API Key ลงโค้ด."
)


def _openai_tools_schema(mcp_tools: list[dict[str, Any]]) -> list[dict[str, Any]]:
    return [
        {
            "type": "function",
            "function": {
                "name": t["name"],
                "description": t["description"],
                "parameters": t["inputSchema"],
            },
        }
        for t in mcp_tools
    ]


def _http_post_json(
    url: str,
    payload: dict[str, Any],
    headers: dict[str, str],
    timeout: int = 12,
) -> dict[str, Any]:
    data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    req = urllib.request.Request(url, data=data, headers=headers, method="POST")
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return json.loads(resp.read().decode("utf-8"))


def _http_get_json(
    url: str,
    headers: dict[str, str],
    timeout: int = 8,
) -> dict[str, Any]:
    req = urllib.request.Request(url, headers=headers, method="GET")
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return json.loads(resp.read().decode("utf-8"))


def _rank_nvidia_models(available_ids: list[str], requested_model: str | None = None) -> list[str]:
    """Rank live NVIDIA NIM model IDs for fast Thai chat & tool calling."""
    live = [
        mid
        for mid in available_ids
        if mid and not any(bad in mid.lower() for bad in _NVIDIA_EXCLUDE_KEYWORDS)
    ]
    live_set = set(live)
    ranked: list[str] = []
    if requested_model and requested_model in live_set:
        ranked.append(requested_model)
    for pref in DEFAULT_NVIDIA_MODEL_PRIORITY:
        if pref in live_set and pref not in ranked:
            ranked.append(pref)
    return ranked or list(DEFAULT_NVIDIA_MODEL_PRIORITY[:3])


def discover_nvidia_models(
    api_key: str,
    requested_model: str | None = None,
    get_fn: Callable[..., dict[str, Any]] = _http_get_json,
    now_ts: float | None = None,
) -> list[str]:
    """Auto-discover active NVIDIA NIM models via /v1/models (cached for 6 hours)."""
    global _nvidia_model_cache
    ts = now_ts if now_ts is not None else time.time()
    cached_at, cached_ids = _nvidia_model_cache
    if cached_ids and (ts - cached_at) < _NVIDIA_MODEL_CACHE_TTL_SEC:
        return _rank_nvidia_models(cached_ids, requested_model=requested_model)
    try:
        resp = get_fn(NVIDIA_MODELS_URL, {"Authorization": f"Bearer {api_key}"}, 8)
        ids = [str(item.get("id", "")).strip() for item in (resp.get("data") or []) if isinstance(item, dict)]
        ids = [i for i in ids if i]
        if ids:
            _nvidia_model_cache = (ts, ids)
            return _rank_nvidia_models(ids, requested_model=requested_model)
    except Exception:
        pass
    return _rank_nvidia_models(list(DEFAULT_NVIDIA_MODEL_PRIORITY), requested_model=requested_model)


def _execute_tool(
    name: str,
    args: dict[str, Any],
    dispatch: dict[str, Callable[..., Any]],
    device: str | None,
) -> dict[str, Any]:
    fn = dispatch.get(name)
    if not fn:
        return {"status": "error", "error": f"Unknown read-only tool: {name}"}
    safe_args = dict(args or {})
    if device and "device" not in safe_args and name in {
        "check_headunit_display",
        "check_gps_status",
        "check_installed_apps",
        "check_launcher_health",
        "media_control",
        "open_car_app",
        "run_full_vehicle_check",
    }:
        safe_args["device"] = device
    return fn(**safe_args)


def call_openai_compatible(
    provider_name: str,
    chat_url: str,
    prompt: str,
    api_key: str,
    models: list[str],
    mcp_tools: list[dict[str, Any]],
    dispatch: dict[str, Callable[..., Any]],
    device: str | None = None,
    post_fn: Callable[..., dict[str, Any]] = _http_post_json,
) -> dict[str, Any]:
    """Try each model in order on any OpenAI-compatible endpoint with read-only tool calling."""
    errors: list[str] = []
    headers = {
        "Authorization": f"Bearer {api_key}",
        "Content-Type": "application/json",
        "X-Title": "NetaV Safe Launcher Hub",
    }
    tools_schema = _openai_tools_schema(mcp_tools)

    for model in models:
        try:
            messages: list[dict[str, Any]] = [
                {"role": "system", "content": SYSTEM_PROMPT},
                {"role": "user", "content": prompt},
            ]
            resp = post_fn(
                chat_url,
                {"model": model, "messages": messages, "tools": tools_schema, "tool_choice": "auto"},
                headers,
                12,
            )
            msg = resp["choices"][0]["message"]
            tool_calls = msg.get("tool_calls") or []
            if tool_calls:
                tc = tool_calls[0]
                t_name = tc["function"]["name"]
                t_args = json.loads(tc["function"].get("arguments") or "{}")
                tool_data = _execute_tool(t_name, t_args, dispatch, device)
                messages.append(msg)
                messages.append(
                    {
                        "role": "tool",
                        "tool_call_id": tc.get("id", "call_0"),
                        "content": json.dumps(tool_data, ensure_ascii=False),
                    }
                )
                follow = post_fn(chat_url, {"model": model, "messages": messages}, headers, 12)
                reply = (follow["choices"][0]["message"].get("content") or "").strip()
                return {
                    "provider": f"{provider_name}:{model}",
                    "tool": t_name,
                    "reply": reply or json.dumps(tool_data, ensure_ascii=False),
                    "data": tool_data,
                }
            reply = (msg.get("content") or "").strip()
            if reply:
                return {"provider": f"{provider_name}:{model}", "tool": "llm_direct", "reply": reply, "data": {}}
            errors.append(f"{model}: empty response")
        except (urllib.error.HTTPError, urllib.error.URLError, KeyError, ValueError, TimeoutError) as exc:
            errors.append(f"{model}: {exc}")
        except Exception as exc:
            errors.append(f"{model}: {exc}")

    raise RuntimeError(f"{provider_name} models failed: " + " | ".join(errors))


def call_openrouter(
    prompt: str,
    api_key: str,
    models: list[str],
    mcp_tools: list[dict[str, Any]],
    dispatch: dict[str, Callable[..., Any]],
    device: str | None = None,
    post_fn: Callable[..., dict[str, Any]] = _http_post_json,
) -> dict[str, Any]:
    return call_openai_compatible(
        "openrouter", OPENROUTER_URL, prompt, api_key, models, mcp_tools, dispatch, device=device, post_fn=post_fn
    )


def call_nvidia_nim(
    prompt: str,
    api_key: str,
    models: list[str],
    mcp_tools: list[dict[str, Any]],
    dispatch: dict[str, Callable[..., Any]],
    device: str | None = None,
    post_fn: Callable[..., dict[str, Any]] = _http_post_json,
) -> dict[str, Any]:
    return call_openai_compatible(
        "nvidia", NVIDIA_CHAT_URL, prompt, api_key, models, mcp_tools, dispatch, device=device, post_fn=post_fn
    )


def call_gemini(
    prompt: str,
    api_key: str,
    model: str = DEFAULT_GEMINI_MODEL,
    post_fn: Callable[..., dict[str, Any]] = _http_post_json,
) -> dict[str, Any]:
    """Fallback text call to Google Gemini API (no hardcoded key)."""
    url = f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent?key={api_key}"
    payload = {
        "systemInstruction": {"parts": [{"text": SYSTEM_PROMPT}]},
        "contents": [{"role": "user", "parts": [{"text": prompt}]}],
        "generationConfig": {"temperature": 0.65, "maxOutputTokens": 256},
    }
    resp = post_fn(url, payload, {"Content-Type": "application/json"}, 12)
    parts = resp["candidates"][0]["content"]["parts"]
    reply = "".join(p.get("text", "") for p in parts).strip()
    if not reply:
        raise RuntimeError("Gemini returned empty text")
    return {"provider": f"gemini:{model}", "tool": "llm_direct", "reply": reply, "data": {}}


def call_gemini_audio(
    audio_base64: str,
    mime_type: str,
    api_key: str,
    model: str = DEFAULT_GEMINI_MODEL,
    post_fn: Callable[..., dict[str, Any]] = _http_post_json,
) -> dict[str, Any]:
    """Transcribe & answer short Thai voice command directly using Gemini audio input."""
    url = f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent?key={api_key}"
    payload = {
        "systemInstruction": {"parts": [{"text": SYSTEM_PROMPT}]},
        "contents": [
            {
                "role": "user",
                "parts": [
                    {
                        "text": (
                            "ขั้นที่ 1: ฟังเสียงภาษาไทยแล้วถอดเป็นข้อความ พร้อมทบทวนแก้คำผิดจากบริบทการขับรถ "
                            "(เช่น 'กลับบ้าาน'->'กลับบ้าน', 'คอนโดฉัน'->'คอนโดของฉัน'). "
                            "ขั้นที่ 2: ตอบสั้นๆ เฉพาะคำสั่งให้ระบบลงมือทำทันที: "
                            "ถ้าขอไปสถานที่/กลับบ้าน/คอนโด ตอบ 'นำทางไป: <ชื่อสถานที่ที่ทบทวนแล้ว>' "
                            "(หรือ 'นำทางไป: กลับบ้าน' ถ้าพูดแค่กลับบ้าน), "
                            "ถ้าแค่เปิดแผนที่ ตอบ 'เปิดแผนที่', "
                            "ถ้าคุมสื่อ/แอป ตอบ 'เปิดยูทูบ'/'เล่นเพลง'/'หยุดเพลง'/'เพิ่มเสียง'/'ลดเสียง'."
                        )
                    },
                    {"inlineData": {"mimeType": mime_type or "audio/mp4", "data": audio_base64}},
                ],
            }
        ],
        "generationConfig": {"temperature": 0.65, "maxOutputTokens": 256},
    }
    resp = post_fn(url, payload, {"Content-Type": "application/json"}, 20)
    parts = resp["candidates"][0]["content"]["parts"]
    reply = "".join(p.get("text", "") for p in parts).strip()
    if not reply:
        raise RuntimeError("Gemini audio returned empty text")
    return {"provider": f"gemini-audio:{model}", "tool": "voice_direct", "reply": reply, "data": {}}


DEFAULT_GEMINI_AUDIO_MODELS = [
    "gemini-3.5-flash-lite",
    "gemini-3.5-flash",
]
DEFAULT_NVIDIA_OMNI_MODEL = "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning"


def call_nvidia_omni_audio(
    audio_base64: str,
    mime_type: str,
    api_key: str,
    model: str = DEFAULT_NVIDIA_OMNI_MODEL,
    post_fn: Callable[..., dict[str, Any]] = _http_post_json,
) -> dict[str, Any]:
    """Fallback Thai voice command via NVIDIA Nemotron 3 Nano Omni (OpenAI-compatible)."""
    audio_fmt = "mp4" if "mp4" in (mime_type or "").lower() else "wav"
    payload = {
        "model": model,
        "messages": [
            {"role": "system", "content": SYSTEM_PROMPT},
            {
                "role": "user",
                "content": [
                    {"type": "text", "text": "ฟังเสียงภาษาไทยนี้แล้วตอบสั้นๆ กระชับสำหรับคนขับรถ Neta V"},
                    {"type": "input_audio", "input_audio": {"data": audio_base64, "format": audio_fmt}},
                ],
            },
        ],
        "temperature": 0.2,
        "max_tokens": 256,
    }
    headers = {"Content-Type": "application/json", "Authorization": f"Bearer {api_key}"}
    resp = post_fn(NVIDIA_CHAT_URL, payload, headers, 20)
    reply = (resp["choices"][0]["message"].get("content") or "").strip()
    if not reply:
        raise RuntimeError("NVIDIA Omni audio returned empty text")
    return {"provider": f"nvidia-audio:{model}", "tool": "voice_direct", "reply": reply, "data": {}}


def call_voice_with_fallback(
    audio_base64: str,
    mime_type: str,
    gemini_keys: list[str] | None = None,
    gemini_models: list[str] | None = None,
    nvidia_api_key: str | None = None,
    post_fn: Callable[..., dict[str, Any]] = _http_post_json,
) -> dict[str, Any]:
    """Multi-key, multi-model voice fallback: Gemini keys/models -> NVIDIA Omni."""
    raw_keys = gemini_keys if gemini_keys is not None else [
        k.strip()
        for k in (os.environ.get("GEMINI_API_KEYS") or os.environ.get("GEMINI_API_KEY", "")).split(",")
        if k.strip()
    ]
    models = gemini_models if gemini_models is not None else list(DEFAULT_GEMINI_AUDIO_MODELS)
    nv_key = (nvidia_api_key if nvidia_api_key is not None else os.environ.get("NVIDIA_API_KEY", "")).strip()

    errors: list[str] = []
    for key in raw_keys:
        for model in models:
            try:
                return call_gemini_audio(audio_base64, mime_type, key, model=model, post_fn=post_fn)
            except Exception as exc:
                errors.append(f"gemini:{model}: {exc}")

    if nv_key:
        try:
            return call_nvidia_omni_audio(audio_base64, mime_type, nv_key, post_fn=post_fn)
        except Exception as exc:
            errors.append(f"nvidia-omni: {exc}")

    raise RuntimeError("; ".join(errors) if errors else "No voice API keys configured on Hub")


def transcribe_voice_to_text(
    audio_base64: str,
    mime_type: str,
    gemini_keys: list[str] | None = None,
    gemini_models: list[str] | None = None,
    nvidia_api_key: str | None = None,
    post_fn: Callable[..., dict[str, Any]] = _http_post_json,
) -> tuple[str, str]:
    """Step 1 of Voice Agent: transcribe Thai audio and review typos -> clean text transcript."""
    prompt = (
        "ถอดเสียงภาษาไทยนี้เป็นข้อความประโยคเดียวเท่านั้น พร้อมแก้คำผิดจากบริบทการขับรถ "
        "(ห้ามตอบคำถาม ห้ามใส่คำอธิบาย ห้ามบอกว่ากำลังหาตำแหน่ง)"
    )
    raw_keys = gemini_keys if gemini_keys is not None else [
        k.strip()
        for k in (os.environ.get("GEMINI_API_KEYS") or os.environ.get("GEMINI_API_KEY", "")).split(",")
        if k.strip()
    ]
    models = gemini_models if gemini_models is not None else list(DEFAULT_GEMINI_AUDIO_MODELS)
    nv_key = (nvidia_api_key if nvidia_api_key is not None else os.environ.get("NVIDIA_API_KEY", "")).strip()

    errors: list[str] = []
    for key in raw_keys:
        for model in models:
            try:
                url = f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent?key={key}"
                payload = {
                    "contents": [
                        {
                            "role": "user",
                            "parts": [
                                {"text": prompt},
                                {"inlineData": {"mimeType": mime_type or "audio/mp4", "data": audio_base64}},
                            ],
                        }
                    ],
                    "generationConfig": {"temperature": 0.0, "maxOutputTokens": 128},
                }
                resp = post_fn(url, payload, {"Content-Type": "application/json"}, 10)
                parts = resp["candidates"][0]["content"]["parts"]
                text = "".join(p.get("text", "") for p in parts).strip().strip('"\' ')
                if text:
                    return (text, f"gemini-stt:{model}")
            except Exception as exc:
                errors.append(f"gemini-stt:{model}: {exc}")

    if nv_key:
        try:
            res = call_nvidia_omni_audio(audio_base64, mime_type, nv_key, post_fn=post_fn)
            return (res["reply"].strip(), res["provider"])
        except Exception as exc:
            errors.append(f"nvidia-stt: {exc}")

    raise RuntimeError("; ".join(errors) if errors else "No voice STT API keys configured on Hub")


def run_voice_agent(
    audio_base64: str,
    mime_type: str,
    mcp_tools: list[dict[str, Any]],
    dispatch: dict[str, Callable[..., Any]],
    local_router_fn: Callable[[str, str | None], tuple[str, str, dict[str, Any]]] | None = None,
    device: str | None = None,
    gemini_keys: list[str] | None = None,
    gemini_models: list[str] | None = None,
    nvidia_api_key: str | None = None,
    post_fn: Callable[..., dict[str, Any]] = _http_post_json,
) -> dict[str, Any]:
    """
    True multi-step Read-Only Voice Agent:
      1. Transcribe & review Thai audio -> clean command text.
      2. Execute multi-step MCP tools (e.g. get_live_gps_fix -> reverse_geocode_location / get_weather_forecast)
         OR emit direct navigation/media action so the job actually finishes end-to-end.
    """
    transcript, stt_provider = transcribe_voice_to_text(
        audio_base64,
        mime_type,
        gemini_keys=gemini_keys,
        gemini_models=gemini_models,
        nvidia_api_key=nvidia_api_key,
        post_fn=post_fn,
    )
    q = transcript.strip()
    steps: list[str] = [f"stt:{stt_provider} -> {q}"]

    # Fast-path 1: Direct saved-pin / destination navigation
    nav_triggers = ("กลับบ้าน", "ไปบ้าน", "ไปคอนโด", "นำทางไป", "เปิดเส้นทางไป", "ไปที่")
    is_short_go = (
        q.startswith("ไป")
        and len(q) > 2
        and not any(skip in q for skip in ("ไปไหน", "ไปเลย", "ไปเรื่อย", "ไปก่อน", "ไปแล้ว", "ไปไหม", "ไปได้ไหม", "ไปกัน"))
    )
    if any(k in q for k in nav_triggers) or is_short_go:
        if "กลับบ้าน" in q or "ไปบ้าน" in q:
            dest = "กลับบ้าน"
        else:
            dest = q
            for kw in ("เปิดแผนที่แล้วนำทางไป", "เปิดแผนที่ไป", "นำทางไป", "เปิดเส้นทางไป", "ไปที่"):
                if kw in dest:
                    dest = dest.split(kw, 1)[1].strip()
                    break
            else:
                if dest.startswith("ไป"):
                    dest = dest[2:].strip()
        if dest:
            steps.append(f"action:navigate -> {dest}")
            return {
                "provider": f"agent:{stt_provider}",
                "tool": "navigate_to",
                "reply": f"นำทางไป: {dest}",
                "data": {"transcript": q, "destination": dest, "steps": steps},
            }

    # Fast-path 2: Live "Where am I?" (get_live_gps_fix -> reverse_geocode_location)
    if any(k in q for k in ("อยู่ที่ไหน", "อยู่ตรงไหน", "ตำแหน่ง", "พิกัด")):
        fix_fn = dispatch.get("get_live_gps_fix")
        geo_fn = dispatch.get("reverse_geocode_location")
        if fix_fn and geo_fn:
            fix = fix_fn(device=device) if device else fix_fn()
            steps.append(f"tool:get_live_gps_fix -> {fix.get('status')}")
            if fix.get("status") == "ok":
                geo = geo_fn(latitude=fix["latitude"], longitude=fix["longitude"])
                steps.append(f"tool:reverse_geocode_location -> {geo.get('place', geo.get('status'))}")
                place = geo.get("place") or f"{fix['latitude']:.5f}, {fix['longitude']:.5f}"
                spd = fix.get("speed_kmh")
                spd_txt = f" • {spd:.0f} km/h" if spd is not None else ""
                return {
                    "provider": f"agent:{stt_provider}+mcp",
                    "tool": "reverse_geocode_location",
                    "reply": f"ตอนนี้คุณอยู่ {place}{spd_txt}",
                    "data": {"transcript": q, "fix": fix, "geo": geo, "steps": steps},
                }

    # Fast-path 3: Live Weather (get_live_gps_fix -> get_weather_forecast)
    if any(k in q for k in ("ฝน", "อากาศ", "อุณหภูมิ", "ร้อนไหม", "หนาวไหม")):
        fix_fn = dispatch.get("get_live_gps_fix")
        wx_fn = dispatch.get("get_weather_forecast")
        if fix_fn and wx_fn:
            fix = fix_fn(device=device) if device else fix_fn()
            steps.append(f"tool:get_live_gps_fix -> {fix.get('status')}")
            if fix.get("status") == "ok":
                wx = wx_fn(latitude=fix["latitude"], longitude=fix["longitude"])
                steps.append(f"tool:get_weather_forecast -> {wx.get('status')}")
                if wx.get("status") == "ok":
                    temp = wx.get("temperature_c")
                    rain = wx.get("precipitation_probability")
                    rain_txt = f" โอกาสฝน {rain}%" if rain is not None else ""
                    summary = wx.get("summary") or ""
                    return {
                        "provider": f"agent:{stt_provider}+mcp",
                        "tool": "get_weather_forecast",
                        "reply": f"อากาศตอนนี้ {temp}°C {summary}{rain_txt}".strip(),
                        "data": {"transcript": q, "fix": fix, "weather": wx, "steps": steps},
                    }

    # General agent loop: resolve through 3-tier LLM + MCP tool calling
    router_fn = local_router_fn or (lambda p, _d: ("local_fallback", p, {}))
    resolved = resolve_with_fallback(
        prompt=q,
        mcp_tools=mcp_tools,
        dispatch=dispatch,
        local_router_fn=router_fn,
        device=device,
        post_fn=post_fn,
    )
    steps.append(f"resolve:{resolved.get('provider')}/{resolved.get('tool')}")
    data = dict(resolved.get("data") or {})
    data["transcript"] = q
    data["steps"] = steps
    return {
        "provider": f"agent:{resolved.get('provider')}",
        "tool": resolved.get("tool", "llm_direct"),
        "reply": resolved.get("reply", q),
        "data": data,
    }


def resolve_with_fallback(
    prompt: str,
    mcp_tools: list[dict[str, Any]],
    dispatch: dict[str, Callable[..., Any]],
    local_router_fn: Callable[[str, str | None], tuple[str, str, dict[str, Any]]],
    device: str | None = None,
    requested_model: str | None = None,
    post_fn: Callable[..., dict[str, Any]] = _http_post_json,
    get_fn: Callable[..., dict[str, Any]] = _http_get_json,
) -> dict[str, Any]:
    """Run Gemini Flash-Lite (fastest TPS for Thai voice) -> NVIDIA NIM -> OpenRouter -> Local MCP router with short-term RAM."""
    fallback_trace: list[str] = []
    prompt_with_ram = _get_memory_context() + prompt

    gem_key = os.environ.get("GEMINI_API_KEY", "").strip()
    if gem_key:
        gem_model = os.environ.get("GEMINI_MODEL", DEFAULT_GEMINI_MODEL).strip() or DEFAULT_GEMINI_MODEL
        try:
            res = call_gemini(prompt_with_ram, gem_key, model=gem_model, post_fn=post_fn)
            res["fallback_trace"] = fallback_trace
            _remember_turn(prompt, res.get("reply", ""))
            return res
        except Exception as exc:
            fallback_trace.append(f"gemini:{gem_model}: {exc}")

    nv_key = os.environ.get("NVIDIA_API_KEY", "").strip()
    if nv_key:
        env_nv = [m.strip() for m in os.environ.get("NVIDIA_MODELS", "").split(",") if m.strip()]
        nv_models = env_nv or discover_nvidia_models(nv_key, requested_model=requested_model, get_fn=get_fn)
        try:
            res = call_nvidia_nim(prompt_with_ram, nv_key, nv_models, mcp_tools, dispatch, device=device, post_fn=post_fn)
            res["fallback_trace"] = fallback_trace
            _remember_turn(prompt, res.get("reply", ""))
            return res
        except Exception as exc:
            fallback_trace.append(str(exc))

    or_key = os.environ.get("OPENROUTER_API_KEY", "").strip()
    if or_key:
        env_models = [m.strip() for m in os.environ.get("OPENROUTER_MODELS", "").split(",") if m.strip()]
        models = list(dict.fromkeys(([requested_model] if requested_model else []) + (env_models or DEFAULT_OPENROUTER_MODELS)))
        try:
            res = call_openrouter(prompt_with_ram, or_key, models, mcp_tools, dispatch, device=device, post_fn=post_fn)
            res["fallback_trace"] = fallback_trace
            _remember_turn(prompt, res.get("reply", ""))
            return res
        except Exception as exc:
            fallback_trace.append(str(exc))

    tool_name, reply, data = local_router_fn(prompt, device)
    _remember_turn(prompt, reply)
    return {
        "provider": "local_router",
        "tool": tool_name,
        "reply": reply,
        "data": data,
        "fallback_trace": fallback_trace,
    }
