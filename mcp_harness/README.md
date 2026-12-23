# NetaV Vehicle Health Check MCP Harness (Read-Only)

MCP server แบบ **Pure Python stdlib** (ไม่ต้อง `pip install` เพิ่ม) เพื่อให้ AI ตรวจเช็คสภาพรถ Neta V เบื้องต้นผ่าน ADB และประเมินผลแบตเตอรี่/อัตราสิ้นเปลืองจริงแบบ **Read-Only**

## เครื่องมือ (Tools) ที่มีให้

| Tool | หน้าที่ |
|---|---|
| `check_headunit_display` | ตรวจเวอร์ชัน Android, CPU ABI, `wm size`, `wm density` |
| `check_gps_status` | ตรวจ `dumpsys location` ว่าจอมี `GPS_PROVIDER` ใช้งานได้จริงหรือไม่ |
| `check_installed_apps` | ตรวจแอปแผนที่, Android Auto, CarPlay, Car Scanner และ NetaV Launcher |
| `check_launcher_health` | ตรวจ crash buffer และ `safe_launcher_logs.txt` |
| `evaluate_battery_health` | ประเมินแบตลูกเล็ก **12V**, **HV SOH %**, **Delta mV**, **BCU latency (ms)** และแพ็ก **112 เซลล์ LFP** (เขียว/เหลือง/แดง) |
| `calculate_ev_efficiency` | คำนวณ `kWh/km`, `km/kWh`, `kWh/100km`, `Wh/km`, `บาท/กม.` |
| `media_control` | ส่งปุ่มสื่อมาตรฐาน (`play_pause`, `next`, `previous`, `vol_up`, `vol_down`, `mute`) ผ่าน ADB |
| `open_car_app` | เปิดแอปใน allowlist (`radio`, `music`, `youtube`, `hur`, `android_auto`, `settings`) |
| `reverse_geocode_location` | แปลงพิกัด `lat/lon` จาก **VK-162 / GPS** เป็นชื่อสถานที่ภาษาไทย (**`ต./อ./จ.`** / **`กทม.`**) ผ่าน OpenStreetMap Nominatim ฟรี (ไม่ต้องมี API Key) |
| `run_full_vehicle_check` | รันการตรวจสอบฝั่ง ADB ทั้งหมดพร้อมกันในคำสั่งเดียว |

## ตัวอย่างการเชื่อมต่อใน MCP Config

```json
{
  "mcpServers": {
    "netav-harness": {
      "command": "py",
      "args": ["d:\\DEV\\NetaV\\mcp_harness\\netav_mcp_server.py"]
    }
  }
}
```

## รัน HTTP MCP Hub (สำหรับ NetaV Launcher บนจอรถ)

```powershell
cd d:\DEV\NetaV\mcp_harness
py netav_mcp_http_hub.py --port 8765 --device 10.64.22.253:5555
```

- ใน **NetaV Launcher** → `LOG` → ตั้งค่า Endpoint URL เป็น `http://<IP_คอมของคุณ>:8765` (ใส่หลาย URL คั่นด้วย `,` เพื่อทำ URL fallback ได้)
- หากต้องการป้องกันด้วย token ให้ตั้ง env var `NETAV_HUB_TOKEN` ก่อนรัน และกรอกค่าเดียวกันในช่อง API Key ของแอป (ไม่ฝัง secret ในโค้ด)
- **ระบบ Fallback 3 ชั้น (Read-Only):**
  1. **OpenRouter (Tool Calling):** ตั้ง `OPENROUTER_API_KEY` (และปรับลิสต์โมเดลสำรองผ่าน `OPENROUTER_MODELS=model1:free,model2:free`)
  2. **Gemini API Fallback:** ตั้ง `GEMINI_API_KEY` (ค่าเริ่มต้น `gemini-2.5-flash-lite`, แก้ได้ผ่าน `GEMINI_MODEL`)
  3. **Local Deterministic MCP Router:** ทำงานได้ทันทีแม้ไม่มี API Key หรือไม่มีเน็ต
- Endpoint เสริม: `GET /health`, `GET /tools`

## รัน Unit Test

```powershell
cd d:\DEV\NetaV\mcp_harness
py -m unittest -v test_netav_mcp.py
```
