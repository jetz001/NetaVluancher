# แผนพัฒนา & ไทม์ไลน์ NetaV Coexist Safe Launcher (`.apk`)

## ไทม์ไลน์รวม (Roadmap & สถานะปัจจุบัน)

```mermaid
flowchart LR
    P0["Phase 0: Done\nADB Diag Script"] --> P1["Phase 1: Done\nKestrel-65 UI + Safe Core\nGPS/Dim/Cost/112-Cell/Voice"]
    P1 --> P2["Phase 2: Done (Draft)\nMedia Bar + ELM327 RO\nMCP Harness + CC Rules"]
    P2 --> G["Next Gate\nทดสอบบนจอ Neta V จริง\n(แถบแอร์ / GPS / ELM327)"]
    G --> P3["Phase 3: Planned (Opt-in)\nAuto แอร์ / Sport-Regen\nAccessibility + OpenHU"]
    P3 --> P4["Phase 4: Planned (Opt-in)\nExternal MCP Hub + Plugins\nWake-Word 'เนต้าวี' Toggle"]
```

| เฟส | รายการหลัก | สถานะ |
|---|---|---|
| **Phase 0** | `scripts/collect_headunit_diag.ps1` (อ่าน `wm size`, `wm density`, `dumpsys window windows`, `dumpsys location`, `pm list packages`, `logcat -d -b crash`) | ✅ เสร็จแล้ว |
| **Phase 1** | Coexist Safe Launcher (`minSdk 26`, `targetSdk 29`), **Kestrel-65 UI**, Extra-Dim `0–80%`, **ตัวเช็ค GPS จริง**, EV Efficiency & ค่าไฟหลายเรท, แบต 12V & **112 เซลล์ (`1P112S` เขียว/เหลือง/แดง)**, **API Key ใส่เองในเครื่อง**, **ปุ่มพูดสั่งงานภาษาไทย (STT)** | ✅ เสร็จแล้ว |
| **Phase 2** | Media Control Bar (`Prev/Play-Pause/Next`), **ELM327 Bluetooth SPP (Read-Only guard)** อ่าน `AT RV` (12V) + BCU `ms` + UDS Mode 22 parser, **MCP Harness** (`mcp_harness/netav_mcp_server.py`, 4/4 tests ผ่าน) | ✅ เสร็จแล้ว |
| **CC Safety** | [docs/SAFETY_BOUNDARIES.md](SAFETY_BOUNDARIES.md) — เขตต้องห้ามที่ AI/โค้ดห้ามเข้า (ECU ขับขี่, CAN write, OEM Launcher/แอร์/กล้อง, API Key) | ✅ เสร็จแล้ว |
| **Testing Gate** | เก็บผลจากจอ **Neta V จริง** (ความสูงแถบแอร์, GPS `dumpsys location`, package เมนูตั้งค่ารถ, ทดสอบ Voice engine & ELM327) | ⏳ รอต่อรถจริง |
| **Phase 3** | Accessibility Macro แบบเปิด-ปิดได้ (**Auto พัดลม/แอร์**, **Sport/Normal & Regen**), Optional `open-headunit` portrait adaptation, Optional System-Wide Extra-Dim, **แจ้งเตือนดูแลรถ & LFP Balance** | ⏳ วางแผนแล้ว |
| **Phase 4** | **External MCP Hub / Plugins** (YouTube Search, Web Browser intent, Weather, EV Charger, Home Assistant — เชื่อมผ่าน `Endpoint URL + API Key` ที่กรอกเองในเครื่อง) + **Optional Wake-Word `"เนต้าวี"` Toggle** (ON/OFF ใน Settings, ค่าเริ่มต้น **OFF**, on-device keyword spotting) | ⏳ วางแผนแล้ว |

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
