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
DEFAULT_OPENROUTER_MODELS = [
    "google/gemini-2.5-flash-lite",
    "meta-llama/llama-3.3-70b-instruct:free",
    "qwen/qwen-2.5-72b-instruct:free",
    "mistralai/mistral-small-3.1-24b-instruct:free",
]
DEFAULT_GEMINI_MODEL = "gemini-2.5-flash-lite"

SYSTEM_PROMPT = (
    "You are NetaV Safe Assistant (Read-Only) for a Neta V EV "
    "(alps/ac8257_demo, Android 9 API 28, 1080x1920 240dpi, 1P112S 38.5 kWh LFP pack). "
    "Answer very concisely in Thai (1-2 short sentences, safe to glance while driving). "
    "Hardware facts: stock head unit has no gps_drv (use VK-162 USB GPS or BT GPS with Mock Location); "
    "storage uses local SQLite 4 tables (trips, charging_sessions, battery_health_logs, maintenance_logs — no Vector DB needed); "
    "audio PTT temp file netav_ptt.m4a is deleted immediately after sending. "
    "Use read-only MCP tools when relevant (including reverse_geocode_location for Thai ต./อ./จ. place names, "
    "check_gps_status, evaluate_battery_health, calculate_ev_efficiency, media_control, open_car_app). "
    "If GPS is unavailable, say 'ไม่สามารถใช้งาน GPS'. "
    "Never invent telemetry, never touch or suggest writing to CAN/ECU/safety-critical vehicle controls, "
    "and never ask the user to commit API keys."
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
        "generationConfig": {"temperature": 0.2, "maxOutputTokens": 256},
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
                    {"text": "ฟังเสียงภาษาไทยนี้แล้วตอบสั้นๆ กระชับสำหรับคนขับรถ Neta V"},
                    {"inlineData": {"mimeType": mime_type or "audio/mp4", "data": audio_base64}},
                ],
            }
        ],
        "generationConfig": {"temperature": 0.2, "maxOutputTokens": 256},
    }
    resp = post_fn(url, payload, {"Content-Type": "application/json"}, 20)
    parts = resp["candidates"][0]["content"]["parts"]
    reply = "".join(p.get("text", "") for p in parts).strip()
    if not reply:
        raise RuntimeError("Gemini audio returned empty text")
    return {"provider": f"gemini-audio:{model}", "tool": "voice_direct", "reply": reply, "data": {}}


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
    """Run NVIDIA NIM (single-key auto-discover) -> OpenRouter -> Gemini -> Local MCP router."""
    fallback_trace: list[str] = []

    nv_key = os.environ.get("NVIDIA_API_KEY", "").strip()
    if nv_key:
        env_nv = [m.strip() for m in os.environ.get("NVIDIA_MODELS", "").split(",") if m.strip()]
        nv_models = env_nv or discover_nvidia_models(nv_key, requested_model=requested_model, get_fn=get_fn)
        try:
            res = call_nvidia_nim(prompt, nv_key, nv_models, mcp_tools, dispatch, device=device, post_fn=post_fn)
            res["fallback_trace"] = fallback_trace
            return res
        except Exception as exc:
            fallback_trace.append(str(exc))

    or_key = os.environ.get("OPENROUTER_API_KEY", "").strip()
    if or_key:
        env_models = [m.strip() for m in os.environ.get("OPENROUTER_MODELS", "").split(",") if m.strip()]
        models = list(dict.fromkeys(([requested_model] if requested_model else []) + (env_models or DEFAULT_OPENROUTER_MODELS)))
        try:
            res = call_openrouter(prompt, or_key, models, mcp_tools, dispatch, device=device, post_fn=post_fn)
            res["fallback_trace"] = fallback_trace
            return res
        except Exception as exc:
            fallback_trace.append(str(exc))

    gem_key = os.environ.get("GEMINI_API_KEY", "").strip()
    if gem_key:
        gem_model = os.environ.get("GEMINI_MODEL", DEFAULT_GEMINI_MODEL).strip() or DEFAULT_GEMINI_MODEL
        try:
            res = call_gemini(prompt, gem_key, model=gem_model, post_fn=post_fn)
            res["fallback_trace"] = fallback_trace
            return res
        except Exception as exc:
            fallback_trace.append(f"gemini:{gem_model}: {exc}")

    tool_name, reply, data = local_router_fn(prompt, device)
    return {
        "provider": "local_router",
        "tool": tool_name,
        "reply": reply,
        "data": data,
        "fallback_trace": fallback_trace,
    }
