# แผนพัฒนา & ไทม์ไลน์ NetaV Coexist Safe Launcher (`.apk`)

## ไทม์ไลน์รวม (Roadmap & สถานะปัจจุบัน)

```mermaid
flowchart LR
    P0["Phase 0: Done\nADB Diag Script"] --> P1["Phase 1: Done\nKestrel-65 / Zen Glass UI\nExtra-Dim / Voice / Safety"]
    P1 --> P2["Phase 2: Done\nSQLite + Auto-Trip + ELM327\nMCP Harness + GitHub Actions"]
    P2 --> G["Testing Gate: Done\nตรวจจอ Neta V จริงแล้ว\n(Android 9 / ไม่มี gps_drv / 12dp)"]
    G --> P3["Phase 3: In Progress\nVK-162 GPS Test + ELM327 PID\nดูแลรถ & Auto พัดลมแอร์"]
    P3 --> P4["Phase 4: In Progress\nHTTP MCP Hub + Live Location\n(รอ Wake-Word 'เนต้าวี' Toggle)"]
```

| เฟส | รายการหลัก | สถานะ |
|---|---|---|
| **Phase 0** | `scripts/collect_headunit_diag.ps1` (อ่าน `wm size`, `wm density`, `dumpsys window windows`, `dumpsys location`, `pm list packages`, `logcat -d -b crash`) | ✅ เสร็จแล้ว |
| **Phase 1** | Coexist Safe Launcher (`minSdk 26`, `targetSdk 29`), **Kestrel-65 UI**, Extra-Dim `0–80%`, **ตัวเช็ค GPS จริง**, EV Efficiency & ค่าไฟหลายเรท, แบต 12V & **112 เซลล์ (`1P112S` เขียว/เหลือง/แดง)**, **API Key ใส่เองในเครื่อง**, **ปุ่มพูดสั่งงานภาษาไทย (STT)** | ✅ เสร็จแล้ว |
| **Phase 2** | Media Control Bar (`Prev/Play-Pause/Next`), **ELM327 Bluetooth SPP (Read-Only guard)** อ่าน `AT RV` (12V) + BCU `ms` + UDS Mode 22 parser, **SQLite 4 ตาราง (`NetaVDatabaseHelper.kt`: `trips`, `charging_sessions`, `battery_health_logs`, `maintenance_logs` + migration + CSV export, ~1.2 MB/ปี)**, **Eager-Start Auto-Trip + Quality-Filter (`< 0.3 กม.`) + Checkpoint (`LiveTripTracker.kt`)**, **MCP Harness** (`netav_mcp_server.py` + `reverse_geocode_location`, 10/10 tests ผ่าน), **GitHub Actions permanent `latest/app-debug.apk`** | ✅ เสร็จแล้ว |
| **CC Safety** | [docs/SAFETY_BOUNDARIES.md](SAFETY_BOUNDARIES.md) — เขตต้องห้ามที่ AI/โค้ดห้ามเข้า (ECU ขับขี่, CAN write, OEM Launcher/แอร์/กล้อง, API Key) | ✅ เสร็จแล้ว |
| **Testing Gate** | เก็บผลจากจอ **Neta V จริง** (`1080×1920`, `240 dpi`, **Android 9 / API 28**, `arm64-v8a`), ปรับ **margin `12/12 dp`** (พอดี 4 แถว 16 ไอคอนไม่ทับแถบแอร์ `160 px`), ลดความสว่างจอระบบต่ำสุด **`10/255`**, ยืนยัน **ไม่มี `gps_drv`/`mnld`/`/dev/*gps*`**, **ไม่มี Native AA** (มีแค่ `net.easyconn`), **ไม่มี GMS/Google Voice**, **ไม่มี Crash** | ✅ เสร็จแล้ว (2026-12-22) |
| **Phase 3** | แจ้งเตือนดูแลรถ & LFP Balance (มีโค้ดแล้ว), **รองรับ `VK-162 USB GPS` (`NmeaParser.kt` + `NmeaParserTest.kt`) + ข้อความไลฟ์ที่อยู่ใต้ตัวนาฬิกา (`ReverseGeocoder.kt` Nominatim ฟรี ย่อ `ต./อ./จ.` / `กทม.` + fallback `⌖ ไม่สามารถใช้งาน GPS`) — รอเสียบทดสอบจริงที่รถ**, **รอจับคู่ ELM327 BT + เพิ่ม UDS Mode 22 PID เฉพาะ Neta V**, **Auto พัดลมแอร์ Macro (Opt-in)** — เก็บพิกัดแถบแอร์ `160 px` ด้วย `uiautomator dump` + ตัวเลือกเซ็นเซอร์ **`Xiaomi Mijia LYWSD03MMC` BLE (~฿159)** หรือสูตรเวลา `"เย็นเร็ว"`, Optional `open-headunit` portrait adaptation | 🔄 กำลังทำ |
| **Phase 4** | **HTTP MCP Hub (`netav_mcp_http_hub.py`) + ระบบ Fallback 3 ชั้น (`llm_fallback.py`: OpenRouter multi-model → Gemini → Local MCP Router) + multi-URL fallback (`McpHubClient.kt`) + ปุ่มเลือกโมเดลแนะนำ 6 ตัว (`SafeDialogs.kt`)**, **MCP `media_control` & `open_car_app` allowlist** (10/10 Python tests ผ่าน), **Zen Glassmorphism UI Redesign (Hero Neta V X-Ray โฉมแท้เต็มคัน + ปุ่มไมค์ใหญ่ `VoiceRecorderHelper` ส่งเสียง `POST /voice` + ปุ่ม `Normal/Sport` ดีเลย์ 3 วิ + Slider เสียง/หรี่ไฟ + Live Trip Toggle `▶ เริ่มทริป / ■ จบทริป` แบบ Zero-Typing ดึง GPS/OBD2/แบตเครื่องอัตโนมัติ + แถบล่าง `HOME | APPS | ANALYSIS | SETTING` + หน้าวิเคราะห์รายวัน/เดือน/ปี + หน้าดูแลรถ/เช็กลิสต์ซ่อมบำรุง & จดค่าใช้จ่าย)**, **LDPlayer `1080×1509` verified**, Optional Wake-Word `"เนต้าวี"` Toggle (Default: **OFF**), แผนถัดไป: **`NetaV Companion` ฝั่งมือถือ (GPS Bridge / Voice / SOCKS5 proxy)** | 🔄 กำลังทำ |

## ผลตรวจฮาร์ดแวร์ Neta V จริง (2026-12-22)

- **ระบบ:** `alps / ac8257_demo`, **Android 9 (API 28)**, `arm64-v8a`, พื้นที่ว่าง **48 GB / 53 GB**
- **หน้าจอ:** `1080×1920 px` (`240 dpi`), แถบบน OEM `252 px` + แถบล่างแอร์ `160 px` — ระบบกันพื้นที่ไว้ให้แล้ว ใช้ margin **`12 / 12 dp`** พอดีเป๊ะ
- **GPS:** ไม่มีไดรเวอร์ `gps_drv` ใน kernel, ไม่มี `mnld`, ไม่มี `/dev/*gps*` (`location reports = 0` แม้กลางแจ้ง) → ทางแก้แนะนำ **Bluetooth GPS Receiver แยก + Mock Location** (ไม่ต้องพึ่งมือถือ)
- **Android Auto:** ROM โรงงานไม่มี Native AA/CarPlay (มีเพียง `net.easyconn` / CarbitLink mirror) → ใช้ **HUR (`gb.xxy.hr`)**, Open-Headunit, หรือ CarlinKit USB Dongle
- **เสียง (STT) Benchmark จริงบน AC8257:** ไม่มี GMS/Google Voice → ทดสอบ **`org.woheller69.whisper`** (F-Droid, MIT, Offline 100%, รองรับ `th-TH`):
  - `Multi-lingual, slow` = **`61,580 ms` (61.6 วินาที)**
  - `Multi-lingual, fast` = **`20,148 ms` (20.1 วินาที)** — เร็วขึ้น 3× แต่ยังช้าเกินใช้จริงในรถ
  - **สรุปแนวทาง:** เปลี่ยนไป **อัดเสียงสั้นๆ ส่ง Online API** (กรอก API Key เองในเครื่อง) เพื่อความเร็ว **~0.5–1.5 วินาที** และแม่นภาษาไทยสูง
- **UX Feedback จากการใช้งานจริง:** ถอดปุ่ม **`โหมดขับขี่`** ออกและขยาย 3 ปุ่มกลาง (`หรี่แสง`, `ค่าไฟ / kWh`, `Sport/Regen`) เป็น **`66dp`** กดง่ายขึ้นขณะขับรถแล้ว
- **ความสว่างจอ:** ลด `screen_brightness` จาก `25` → **`10 / 255`** (ต่ำสุดของฮาร์ดแวร์) + ใช้ปุ่ม **Extra-Dim** (`40–80%`) เพิ่มตอนกลางคืน
- **ฟีดแบ็กแอร์จริง & เซ็นเซอร์ (Neta V):** ปรับตัวเลขอุณหภูมิแทบไม่ค่อยเห็นผล — **การปรับระดับพัดลมแอร์** คุมความเย็น/ช้าเร็วได้ชัดเจนกว่ามาก → Phase 3 เน้น **คุมพัดลม (เบา / กลาง / แรง / เย็นเร็ว)** ผ่าน UI Macro (ไม่เขียน CAN/ECU) — ตัวเลือกเซ็นเซอร์อุณหภูมิรีเทิร์นที่เช็กราคาจริงบน Lazada TH: **`Xiaomi Mijia LYWSD03MMC` BLE (฿159–฿195, แนะนำ)** หรือ **`TEMPer` USB (฿342–฿456)**
- **USB Hub & การจำอุปกรณ์อัตโนมัติ:** แยกอุปกรณ์ด้วย **`VID:PID`** (`VK-162` = `1546:01a7`, `TEMPer USB` = ตามล็อต เช่น `0c45:7401` / `413d:2107`) ไม่ผูกเลขพอร์ต → สลับช่องใน Hub ได้อัตโนมัติ (เพิ่ม `device_filter.xml` เมื่อได้ของจริง) กินไฟรวม `< 100 mA` ใช้ Hub สายสั้นธรรมดาได้ (เลี่ยงพ่วง Flash Drive/Dongle CarPlay กินไฟสูงร่วมกัน)
- **กลยุทธ์แผนที่ (ไม่ลง GMS เต็มชุด):** แนะนำ **`Waze`** (จราจรสดไทย, ~150 MB, RAM ~250–400 MB) คู่กับ **`Organic Maps` / OpenStreetMap** (Offline 100%, แผนที่ไทย ~400 MB, RAM ~120–200 MB, ไม่มีโฆษณา) แทนการยัด Google Play Services ที่อาจทำให้ ROM รวนหรือ RAM เต็ม
- **OBD2 / Bluetooth:** `NETA_E815A0006` เปิดอยู่ แต่ยังไม่ได้จับคู่กับหัวอ่าน ELM327 (`Bonded devices` ว่าง)

## สถาปัตยกรรม Phase 4 (External MCP Hub & Wake-Word)

```text
[On-device Wake Word: "เนต้าวี"]  (Toggle ON/OFF • Default: OFF • ไม่สตรีมเสียงก่อนปลุกออกเน็ต)
   │  หรือกดปุ่ม [🎤 พูดสั่งงาน] (Push-to-Talk fallback เสมอ)
   ▼
[Speech-to-Text ภาษาไทย]
   ├── คำสั่งเร็วในรถ (แผนที่ / แบต / ค่าไฟ / หรี่แสง / เพลง / YouTube) → Local Router / Android Intent
   └── คำถามซับซ้อน / ปลั๊กอินภายนอก ──HTTPS + Local API Key──▶ [MCP Hub (คอมบ้าน / Cloud / RPi)]
                                                                   ├── netav-harness (Read-Only)
                                                                   ├── YouTube / Web Search plugin
                                                                   ├── Weather / EV Charger plugin
                                                                   └── Home Assistant (Smart Home)
```

## จุด CC / ความปลอดภัยหลัก

- อ่านรายละเอียดเต็มที่ [docs/SAFETY_BOUNDARIES.md](SAFETY_BOUNDARIES.md)
- **ห้าม** เขียน/ส่งคำสั่งเข้า CAN bus / ECU ขับขี่, **ห้าม** ปิด/ลบ OEM Launcher/แอร์/กล้อง, และ **ห้าม** ฝัง API Key ลงในโค้ดหรือ push ขึ้น GitHub
- **คำเตือน Developer Mode บนจอรถ:** เมื่อเปิดโหมดผู้พัฒนาไว้ อุปกรณ์อื่นใน Wi-Fi เดียวกันอาจส่งคำสั่งผ่าน ADB ได้โดยไม่ถาม — **ห้ามต่อ Wi-Fi สาธารณะหรือ Hotspot ของคนที่ไม่รู้จัก**
- **Assets ลิขสิทธิ์:** โฟลเดอร์ `assets_ref/` ถูกกันไว้ใน `.gitignore` แล้ว เพื่อไม่ให้ไฟล์อ้างอิงภายนอกหลุดขึ้น GitHub
- **Voice Temp Audio:** `cacheDir/netav_ptt.m4a` (max 10s, ~40 KB) ถูกลบทิ้งใน `finally {}` หลังส่ง API ทุกครั้ง ไม่มีไฟล์เสียงค้างสะสม
- **Data Storage (No Vector DB):** ข้อมูลทั้งหมดเป็น Structured Time-Series ใน SQLite (~1.2 MB/ปี เทียบพื้นที่ว่างจริง `48 GB`) — **ไม่จำเป็นต้องใช้ Embedding / Vector DB** บนจอรถ
- ใช้โหมด **Coexist** (ไม่ประกาศ `CATEGORY_HOME`, ไม่ใช้ `SYSTEM_ALERT_WINDOW`, `BIND_ACCESSIBILITY_SERVICE`, `RECEIVE_BOOT_COMPLETED`, หรือ `android.uid.system` ใน Core v1–v2)
- Wake-Word `"เนต้าวี"` ต้องเป็น **opt-in (Default: OFF)** และทำงาน **on-device** เท่านั้นก่อนตรวจเจอคำปลุก เพื่อประหยัดแบต/เน็ต Hotspot และรักษาความเป็นส่วนตัว
