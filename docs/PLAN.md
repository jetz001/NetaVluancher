# แผนพัฒนา & ไทม์ไลน์ NetaV Coexist Safe Launcher (`.apk`)

## ไทม์ไลน์รวม (Roadmap & สถานะปัจจุบัน)

```mermaid
flowchart LR
    P0["Phase 0: Done\nADB Diag Script"] --> P1["Phase 1: Done\nKestrel-65 UI + Safe Core\nGPS/Dim/Cost/112-Cell/Voice"]
    P1 --> P2["Phase 2: Done (Draft)\nMedia Bar + ELM327 RO\nMCP Harness + CC Rules"]
    P2 --> G["Testing Gate: Done\nตรวจจอ Neta V จริงแล้ว\n(Android 9 / ไม่มี gps_drv / 12dp)"]
    G --> P3["Phase 3: In Progress\nดูแลรถ & LFP Balance\n(รอ OBD2 PID / Macro Opt-in)"]
    P3 --> P4["Phase 4: In Progress\nHTTP MCP Hub + Whisper Offline\n(รอ Wake-Word 'เนต้าวี' Toggle)"]
```

| เฟส | รายการหลัก | สถานะ |
|---|---|---|
| **Phase 0** | `scripts/collect_headunit_diag.ps1` (อ่าน `wm size`, `wm density`, `dumpsys window windows`, `dumpsys location`, `pm list packages`, `logcat -d -b crash`) | ✅ เสร็จแล้ว |
| **Phase 1** | Coexist Safe Launcher (`minSdk 26`, `targetSdk 29`), **Kestrel-65 UI**, Extra-Dim `0–80%`, **ตัวเช็ค GPS จริง**, EV Efficiency & ค่าไฟหลายเรท, แบต 12V & **112 เซลล์ (`1P112S` เขียว/เหลือง/แดง)**, **API Key ใส่เองในเครื่อง**, **ปุ่มพูดสั่งงานภาษาไทย (STT)** | ✅ เสร็จแล้ว |
| **Phase 2** | Media Control Bar (`Prev/Play-Pause/Next`), **ELM327 Bluetooth SPP (Read-Only guard)** อ่าน `AT RV` (12V) + BCU `ms` + UDS Mode 22 parser, **MCP Harness** (`mcp_harness/netav_mcp_server.py`, 4/4 tests ผ่าน) | ✅ เสร็จแล้ว |
| **CC Safety** | [docs/SAFETY_BOUNDARIES.md](SAFETY_BOUNDARIES.md) — เขตต้องห้ามที่ AI/โค้ดห้ามเข้า (ECU ขับขี่, CAN write, OEM Launcher/แอร์/กล้อง, API Key) | ✅ เสร็จแล้ว |
| **Testing Gate** | เก็บผลจากจอ **Neta V จริง** (`1080×1920`, `240 dpi`, **Android 9 / API 28**, `arm64-v8a`), ปรับ **margin `12/12 dp`** (พอดี 4 แถว 16 ไอคอนไม่ทับแถบแอร์ `160 px`), ลดความสว่างจอระบบต่ำสุด **`10/255`**, ยืนยัน **ไม่มี `gps_drv`/`mnld`/`/dev/*gps*`**, **ไม่มี Native AA** (มีแค่ `net.easyconn`), **ไม่มี GMS/Google Voice**, **ไม่มี Crash** | ✅ เสร็จแล้ว (2026-12-22) |
| **Phase 3** | แจ้งเตือนดูแลรถ & LFP Balance (มีโค้ดแล้ว), **รอจับคู่ ELM327 BT + เพิ่ม UDS Mode 22 PID เฉพาะ Neta V**, Optional Accessibility Macro (**Auto แอร์/Sport-Regen**), Optional `open-headunit` portrait adaptation | 🔄 กำลังทำ |
| **Phase 4** | **HTTP MCP Hub (`mcp_harness/netav_mcp_http_hub.py`) + `McpHubClient.kt` + fallback คำสั่งด่วน MCP** (ใช้งานได้แล้ว), **Voice STT เปลี่ยนแนวทางหลักเป็น Online API** (Groq/OpenAI Whisper/Gemini ผ่าน `Endpoint + API Key` ที่กรอกเองในเครื่อง — เร็ว ~0.5–1.5s), เก็บ `org.woheller69.whisper` Offline เป็นสำรอง, **ปรับ UX แถวปุ่มกลาง (ถอด `โหมดขับขี่` → ขยายปุ่มใหญ่กดง่าย)**, Optional Wake-Word `"เนต้าวี"` Toggle (Default: **OFF**) | 🔄 กำลังทำ |

## ผลตรวจฮาร์ดแวร์ Neta V จริง (2026-12-22)

- **ระบบ:** `alps / ac8257_demo`, **Android 9 (API 28)**, `arm64-v8a`, พื้นที่ว่าง **48 GB / 53 GB**
- **หน้าจอ:** `1080×1920 px` (`240 dpi`), แถบบน OEM `252 px` + แถบล่างแอร์ `160 px` — ระบบกันพื้นที่ไว้ให้แล้ว ใช้ margin **`12 / 12 dp`** พอดีเป๊ะ
- **GPS:** ไม่มีไดรเวอร์ `gps_drv` ใน kernel, ไม่มี `mnld`, ไม่มี `/dev/*gps*` (`location reports = 0` แม้กลางแจ้ง) → ทางแก้แนะนำ **Bluetooth GPS Receiver แยก + Mock Location** (ไม่ต้องพึ่งมือถือ)
- **Android Auto:** ROM โรงงานไม่มี Native AA/CarPlay (มีเพียง `net.easyconn` / CarbitLink mirror) → ใช้ **HUR (`gb.xxy.hr`)**, Open-Headunit, หรือ CarlinKit USB Dongle
- **เสียง (STT) Benchmark จริงบน AC8257:** ไม่มี GMS/Google Voice → ทดสอบ **`org.woheller69.whisper`** (F-Droid, MIT, Offline 100%, รองรับ `th-TH`):
  - `Multi-lingual, slow` = **`61,580 ms` (61.6 วินาที)**
  - `Multi-lingual, fast` = **`20,148 ms` (20.1 วินาที)** — เร็วขึ้น 3× แต่ยังช้าเกินใช้จริงในรถ
  - **สรุปแนวทาง:** เปลี่ยนไป **อัดเสียงสั้นๆ ส่ง Online API** (กรอก API Key เองในเครื่อง) เพื่อความเร็ว **~0.5–1.5 วินาที** และแม่นภาษาไทยสูง
- **UX Feedback จากการใช้งานจริง:** ปุ่ม **`โหมดขับขี่`** ไม่ค่อยได้ใช้และแถวกลาง 4 ปุ่มเล็กกดเล็งยากขณะขับรถ → เตรียมเอาออกและขยายปุ่มหลักให้ใหญ่ขึ้น
- **ความสว่างจอ:** ลด `screen_brightness` จาก `25` → **`10 / 255`** (ต่ำสุดของฮาร์ดแวร์) + ใช้ปุ่ม **Extra-Dim** (`40–80%`) เพิ่มตอนกลางคืน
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
- ใช้โหมด **Coexist** (ไม่ประกาศ `CATEGORY_HOME`, ไม่ใช้ `SYSTEM_ALERT_WINDOW`, `BIND_ACCESSIBILITY_SERVICE`, `RECEIVE_BOOT_COMPLETED`, หรือ `android.uid.system` ใน Core v1–v2)
- Wake-Word `"เนต้าวี"` ต้องเป็น **opt-in (Default: OFF)** และทำงาน **on-device** เท่านั้นก่อนตรวจเจอคำปลุก เพื่อประหยัดแบต/เน็ต Hotspot และรักษาความเป็นส่วนตัว
