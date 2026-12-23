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
import urllib.error
import urllib.request
from typing import Any, Callable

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


def call_openrouter(
    prompt: str,
    api_key: str,
    models: list[str],
    mcp_tools: list[dict[str, Any]],
    dispatch: dict[str, Callable[..., Any]],
    device: str | None = None,
    post_fn: Callable[..., dict[str, Any]] = _http_post_json,
) -> dict[str, Any]:
    """Try each OpenRouter model in order with read-only tool-calling support."""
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
                OPENROUTER_URL,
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
                follow = post_fn(OPENROUTER_URL, {"model": model, "messages": messages}, headers, 12)
                reply = (follow["choices"][0]["message"].get("content") or "").strip()
                return {
                    "provider": f"openrouter:{model}",
                    "tool": t_name,
                    "reply": reply or json.dumps(tool_data, ensure_ascii=False),
                    "data": tool_data,
                }
            reply = (msg.get("content") or "").strip()
            if reply:
                return {"provider": f"openrouter:{model}", "tool": "llm_direct", "reply": reply, "data": {}}
            errors.append(f"{model}: empty response")
        except (urllib.error.HTTPError, urllib.error.URLError, KeyError, ValueError, TimeoutError) as exc:
            errors.append(f"{model}: {exc}")
        except Exception as exc:
            errors.append(f"{model}: {exc}")

    raise RuntimeError("OpenRouter models failed: " + " | ".join(errors))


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
) -> dict[str, Any]:
    """Run OpenRouter (multi-model) -> Gemini -> Local deterministic MCP router."""
    fallback_trace: list[str] = []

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
