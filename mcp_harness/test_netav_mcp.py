import json
import os
import unittest
from unittest.mock import patch

import llm_fallback
import netav_mcp_http_hub as hub
import netav_mcp_server as srv


class NetaVMcpHarnessTest(unittest.TestCase):
    def test_initialize_and_tools_list(self):
        init = srv.handle_request({"jsonrpc": "2.0", "id": 1, "method": "initialize"})
        self.assertEqual(init["result"]["serverInfo"]["name"], "netav-vehicle-harness")

        listed = srv.handle_request({"jsonrpc": "2.0", "id": 2, "method": "tools/list"})
        names = {t["name"] for t in listed["result"]["tools"]}
        self.assertIn("check_gps_status", names)
        self.assertIn("evaluate_battery_health", names)
        self.assertIn("calculate_ev_efficiency", names)
        self.assertIn("run_full_vehicle_check", names)

    def test_evaluate_battery_health(self):
        res = srv.evaluate_battery_health(
            aux_12v_voltage=12.6,
            is_ready_or_charging=False,
            hv_soh_percent=94.5,
            bcu_latency_ms=48,
            cell_voltages=[3.290, 3.292, 3.291, 3.240],
        )
        self.assertEqual(res["checks"]["aux_12v"]["level"], "NORMAL")
        self.assertEqual(res["checks"]["hv_soh"]["level"], "NORMAL")
        self.assertEqual(res["checks"]["bcu_latency_ms"]["level"], "NORMAL")
        self.assertEqual(res["checks"]["cell_pack"]["warning_count"], 1)
        self.assertEqual(res["overall_level"], "LOW")

    def test_calculate_ev_efficiency(self):
        res = srv.calculate_ev_efficiency(80.0, 60.0, 50.0, battery_capacity_kwh=38.5, baht_per_kwh=2.60)
        self.assertEqual(res["status"], "ok")
        self.assertAlmostEqual(res["energy_used_kwh"], 7.7, places=2)
        self.assertAlmostEqual(res["baht_per_km"], 0.40, places=2)

    def test_tools_call_dispatch(self):
        resp = srv.handle_request(
            {
                "jsonrpc": "2.0",
                "id": 3,
                "method": "tools/call",
                "params": {
                    "name": "calculate_ev_efficiency",
                    "arguments": {"soc_start_percent": 90, "soc_end_percent": 80, "distance_km": 25},
                },
            }
        )
        data = json.loads(resp["result"]["content"][0]["text"])
        self.assertEqual(data["status"], "ok")

    def test_hub_route_prompt_gps(self):
        with patch.object(
            srv,
            "check_gps_status",
            return_value={"status": "warning", "verdict": "provider_present_waiting_fix"},
        ):
            tool_name, reply, _ = hub.route_prompt("เช็คจีพีเอสหน่อย")
            self.assertEqual(tool_name, "check_gps_status")
            self.assertIn("GPS", reply)

    def test_hub_route_prompt_display(self):
        with patch.object(
            srv,
            "check_headunit_display",
            return_value={
                "status": "ok",
                "android_release": "9",
                "sdk": "28",
                "wm_size": "Physical size: 1080x1920",
                "wm_density": "Physical density: 240",
                "cpu_abi": "arm64-v8a",
            },
        ):
            tool_name, reply, _ = hub.route_prompt("ความละเอียดจอเท่าไร")
            self.assertEqual(tool_name, "check_headunit_display")
            self.assertIn("1080x1920", reply)

    def test_openrouter_model_fallback_and_tool_call(self):
        calls = []

        def fake_post(url, payload, headers, timeout):
            calls.append(payload["model"])
            if payload["model"] == "model-a:free":
                raise RuntimeError("HTTP 429 rate limited")
            if "tools" in payload:
                return {
                    "choices": [
                        {
                            "message": {
                                "role": "assistant",
                                "tool_calls": [
                                    {
                                        "id": "tc1",
                                        "function": {
                                            "name": "calculate_ev_efficiency",
                                            "arguments": json.dumps(
                                                {"soc_start_percent": 90, "soc_end_percent": 80, "distance_km": 25}
                                            ),
                                        },
                                    }
                                ],
                            }
                        }
                    ]
                }
            return {"choices": [{"message": {"role": "assistant", "content": "กินไฟ 6.49 km/kWh ครับ"}}]}

        res = llm_fallback.call_openrouter(
            prompt="คำนวณอัตราสิ้นเปลือง",
            api_key="test-key",
            models=["model-a:free", "model-b:free"],
            mcp_tools=srv.TOOLS,
            dispatch=srv.DISPATCH,
            post_fn=fake_post,
        )
        self.assertEqual(calls[0], "model-a:free")
        self.assertEqual(res["provider"], "openrouter:model-b:free")
        self.assertEqual(res["tool"], "calculate_ev_efficiency")
        self.assertIn("6.49", res["reply"])

    def test_resolve_falls_back_to_gemini_then_local(self):
        def always_fail(url, payload, headers, timeout):
            if "openrouter.ai" in url:
                raise RuntimeError("429")
            return {"candidates": [{"content": {"parts": [{"text": "ตอบจาก Gemini สำรองครับ"}]}}]}

        with patch.dict(os.environ, {"OPENROUTER_API_KEY": "or-k", "GEMINI_API_KEY": "gem-k"}, clear=False):
            res = llm_fallback.resolve_with_fallback(
                prompt="สวัสดี",
                mcp_tools=srv.TOOLS,
                dispatch=srv.DISPATCH,
                local_router_fn=lambda p, d: ("local", "local-reply", {}),
                post_fn=always_fail,
            )
            self.assertEqual(res["provider"], "gemini:gemini-3.5-flash-lite")
            self.assertEqual(res["reply"], "ตอบจาก Gemini สำรองครับ")
            self.assertTrue(len(res["fallback_trace"]) == 1)

        with patch.dict(os.environ, {"OPENROUTER_API_KEY": "", "GEMINI_API_KEY": ""}, clear=False):
            res_local = llm_fallback.resolve_with_fallback(
                prompt="เช็คจีพีเอส",
                mcp_tools=srv.TOOLS,
                dispatch=srv.DISPATCH,
                local_router_fn=lambda p, d: ("check_gps_status", "GPS local fallback", {}),
                post_fn=always_fail,
            )
            self.assertEqual(res_local["provider"], "local_router")
            self.assertEqual(res_local["tool"], "check_gps_status")

    def test_media_control_and_radio_routing(self):
        with patch.object(srv, "connected_devices", return_value=["10.0.0.2:5555"]), patch.object(
            srv, "run_adb", return_value=(0, "", "")
        ) as mock_adb:
            tool_name, reply, data = hub.route_prompt("เพลงถัดไป")
            self.assertEqual(tool_name, "media_control")
            self.assertEqual(data["keycode"], "KEYCODE_MEDIA_NEXT")
            self.assertIn("ถัดไป", reply)
            self.assertTrue(mock_adb.called)

        tool_name, reply, data = hub.route_prompt("ปรับแอร์ 24 องศา")
        self.assertEqual(tool_name, "hvac_info")
        self.assertEqual(data["status"], "pending_ui_map")
        self.assertIn("uiautomator", reply)

        bad = srv.media_control("rm_rf_ecu")
        self.assertEqual(bad["status"], "error")

    def test_open_car_app_allowlist(self):
        with patch.object(srv, "connected_devices", return_value=["10.0.0.2:5555"]), patch.object(
            srv,
            "run_adb",
            side_effect=[
                (0, "package:com.ts.dvdplayer\npackage:gb.xxy.hr", ""),
                (0, "Events injected: 1", ""),
            ],
        ):
            res = srv.open_car_app("radio")
            self.assertEqual(res["status"], "ok")
            self.assertEqual(res["package"], "com.ts.dvdplayer")

        blocked = srv.open_car_app("ecu_flasher")
        self.assertEqual(blocked["status"], "error")

    def test_weather_routing_and_tts_synthesis(self):
        with patch.object(
            srv,
            "check_gps_status",
            return_value={"status": "ok", "verdict": "ready", "last_gps_lat_lon": [13.7563, 100.5018]},
        ), patch.object(
            srv,
            "get_weather_forecast",
            return_value={
                "status": "ok",
                "badge": "31°C ☀️",
                "summary_th": "แดดออก",
                "rain_prob_3h_pct": 10,
            },
        ):
            tool_name, reply, _ = hub.route_prompt("ฝนจะตกไหม")
            self.assertEqual(tool_name, "get_weather_forecast")
            self.assertIn("31°C", reply)
            self.assertIn("10%", reply)

        cleaned = hub._clean_text_for_tts("เช็ค **GPS** https://example.com   พร้อมใช้")
        self.assertEqual(cleaned, "เช็ค GPS พร้อมใช้")

        audio, source = hub.synthesize_tts_mp3("อากาศแจ่มใสครับ", fetch_fn=lambda url: b"ID3fake_mp3")
        self.assertEqual(audio, b"ID3fake_mp3")
        self.assertEqual(source, "hub_tts_google_translate")

    def test_nvidia_auto_discover_and_fallback(self):
        llm_fallback._nvidia_model_cache = (0.0, [])
        fake_models = {
            "data": [
                {"id": "nvidia/embed-qa-4"},
                {"id": "nvidia/nemotron-3.5-bolt-e4b"},
                {"id": "nvidia/nemotron-3.5-lightning-30b-a3b"},
                {"id": "qwen/qwen4-35b-a3b"},
                {"id": "fastino/gliner2-pii"},
            ]
        }
        ranked = llm_fallback.discover_nvidia_models(
            "nv-test", get_fn=lambda url, headers, timeout: fake_models, now_ts=1000.0
        )
        self.assertEqual(
            ranked,
            ["qwen/qwen4-35b-a3b", "nvidia/nemotron-3.5-lightning-30b-a3b", "nvidia/nemotron-3.5-bolt-e4b"],
        )

        with patch.dict(os.environ, {"NVIDIA_API_KEY": "nv-test", "OPENROUTER_API_KEY": "", "GEMINI_API_KEY": ""}, clear=False):
            res = llm_fallback.resolve_with_fallback(
                prompt="สวัสดี",
                mcp_tools=srv.TOOLS,
                dispatch=srv.DISPATCH,
                local_router_fn=lambda p, d: ("local", "fallback", {}),
                get_fn=lambda url, headers, timeout: fake_models,
                post_fn=lambda url, payload, headers, timeout: {
                    "choices": [{"message": {"role": "assistant", "content": "ตอบจาก NVIDIA Qwen ครับ"}}]
                },
            )
            self.assertEqual(res["provider"], "nvidia:qwen/qwen4-35b-a3b")
            self.assertIn("NVIDIA Qwen", res["reply"])


    def test_run_voice_agent_completes_location_chain(self) -> None:
        calls: list[str] = []

        def fake_post(url: str, payload: dict, headers: dict, timeout: int) -> dict:
            return {"candidates": [{"content": {"parts": [{"text": "ตอนนี้ฉันอยู่ที่ไหน"}]}}]}

        def fake_fix(device: str | None = None) -> dict:
            calls.append("get_live_gps_fix")
            return {"status": "ok", "latitude": 13.7563, "longitude": 100.5018, "speed_kmh": 42.0}

        def fake_geo(latitude: float, longitude: float) -> dict:
            calls.append("reverse_geocode_location")
            return {"status": "ok", "place": "ต.ตัวอย่าง อ.เมือง จ.กรุงเทพฯ"}

        res = llm_fallback.run_voice_agent(
            audio_base64="AAAA",
            mime_type="audio/mp4",
            mcp_tools=srv.TOOLS,
            dispatch={"get_live_gps_fix": fake_fix, "reverse_geocode_location": fake_geo},
            gemini_keys=["fake-key"],
            post_fn=fake_post,
        )
        self.assertEqual(calls, ["get_live_gps_fix", "reverse_geocode_location"])
        self.assertEqual(res["tool"], "reverse_geocode_location")
        self.assertIn("ต.ตัวอย่าง อ.เมือง จ.กรุงเทพฯ", res["reply"])
        self.assertIn("42 km/h", res["reply"])


if __name__ == "__main__":
    unittest.main()
