import json
import unittest
from unittest.mock import patch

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


if __name__ == "__main__":
    unittest.main()
