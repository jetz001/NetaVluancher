# แผนพัฒนา, ไทม์ไลน์ & AI Handoff Playbook — NetaV Safe Launcher (`.apk`)

> **สำหรับ AI / Antigravity บนโน้ตบุ๊กเครื่องที่เอาไปที่รถ:**
> อ่านไฟล์นี้ + [SAFETY_BOUNDARIES.md](SAFETY_BOUNDARIES.md) ก่อนลงมือทุกครั้ง
> **CI/CD:** ไม่ต้อง build APK ในเครื่องซ้ำ — push ขึ้น `main` แล้ว GitHub Actions จะ build และอัปเดตลิงก์ถาวรให้อัตโนมัติ:
> `https://github.com/jetz001/NetaVluancher/releases/download/latest/app-debug.apk`

---

## ไทม์ไลน์รวม (Roadmap & สถานะปัจจุบัน)

```mermaid
flowchart LR
    P0["Phase 0: Done\nADB Diag Script"] --> P1["Phase 1: Done\nZen Glass / X-Ray UI\nExtra-Dim / Safety"]
    P1 --> P2["Phase 2: Done\nSQLite 4 ตาราง + Auto-Trip\nELM327 RO + MCP 10 tools + CI"]
    P2 --> G["Testing Gate: Done\nตรวจจอ Neta V จริงแล้ว\n(Android 9 / ไม่มี gps_drv)"]
    G --> VK["VK-162 Live: Done\nUsbGpsClient hAcc=4m\nOrganic Maps + Aurora"]
    VK --> P3["NEXT - Phase 3: In Progress\nELM327 BT / TPMS Mode 22\nAC 160px dump + Auto พัดลม"]
    P3 --> P4["Phase 4: In Progress\nHub Thai TTS + Health Check\nBrave + Open-Meteo (รอเทสต์)"]
```

| เฟส | รายการหลัก | สถานะ |
|---|---|---|
| **Phase 0** | `scripts/collect_headunit_diag.ps1` (อ่าน `wm size`, `wm density`, `dumpsys window windows`, `dumpsys location`, `pm list packages`, `logcat -d -b crash`) | ✅ เสร็จแล้ว |
| **Phase 1** | Coexist Safe Launcher (`minSdk 26`, `targetSdk 29`), **Zen Glassmorphism + Neta V X-Ray Hero**, **Extra-Dim `0–80%`**, **ตัวเช็ค GPS จริง**, EV Efficiency & ค่าไฟหลายเรท, แบต 12V & **112 เซลล์ (`1P112S` เขียว/เหลือง/แดง)**, **หน้า `SETTING` จัด 4 หมวดหมู่ (`ScrollView`: หน้าจอ, เสียง/AI, ข้อมูลรถ/EV, ระบบ/Logs) รวม `API Key`, `Health Check`, และ `Log/Crash` ไว้ด้านใน + สวิตช์ `ON/OFF` ครบทุกฟีเจอร์**, **ปุ่มพูดสั่งงานภาษาไทย + ลบ `netav_ptt.m4a` ใน `finally {}`**, **`Waze` / `Organic Maps` / `Petal Maps` auto-detect**, **`Brave` / `Kiwi` browser priority**, **`PugEV` / `PlugShare` & `LINE` (QR sub-device login) voice shortcuts & Waze deep link** | ✅ เสร็จแล้ว |
| **Phase 2** | **Media Control Bar + `MediaSessionListenerService`** (แสดงชื่อคลิป/เพลงสดจาก Brave background YouTube / Spotify / Radio + คุม Play/Pause/Prev/Next), **ELM327 Bluetooth SPP (Read-Only guard)** อ่าน `AT RV` (12V) + BCU `ms` + UDS Mode 22 parser, **SQLite 4 ตาราง (`NetaVDatabaseHelper.kt` + migrate ใน `MainActivity.onCreate` + CSV export, ~1.2 MB/ปี, ไม่ต้องใช้ Vector DB)**, **Eager-Start Auto-Trip (`autoTripEnabled` Default `ON` ใน `SETTING` + เด้งเตือน Toast ทันทีที่ได้ GPS/`VK-162` fix + Quality-Filter `< 0.3 กม.` + `LiveTripTracker.kt`)**, **MCP Harness 13 tools** (`netav_mcp_server.py` + `reverse_geocode_location` + `get_weather_forecast` + `check/set_floating_mic_overlay` + `"line"` allowlist, **11/11 tests**), **GitHub Actions `latest/app-debug.apk`** | ✅ เสร็จแล้ว |
| **CC Safety** | [docs/SAFETY_BOUNDARIES.md](SAFETY_BOUNDARIES.md) — เขตต้องห้ามที่ AI/โค้ดห้ามเข้า | ✅ เสร็จแล้ว |
| **Testing Gate** | จอ Neta V จริง: `alps/ac8257_demo`, **Android 9 (API 28)**, `arm64-v8a`, `1080×1920`, `240 dpi`, top `252 px` / bottom AC `160 px`, margin `12/12 dp`, brightness `10/255`, **ไม่มี `gps_drv`**, ไม่มี Native AA, ไม่มี GMS/Google Voice, ว่าง `48 GB / 53 GB` | ✅ เสร็จแล้ว (2026-12-22) |
| **VK-162 Live** | `UsbGpsClient.kt` (pure Android `UsbManager` CDC-ACM reader + **built-in Mock Location Bridge** `addTestProvider`, zero libs, no root) + `NmeaParser.kt` + `ReverseGeocoder.kt` + `res/xml/device_filter.xml` (`VID 0x1546`, `PID 0x01a7`) — **ทดสอบจริงบน Neta V แล้ว**: ล็อกดาวเทียมสด **`⌖ อ.ลาดหลุมแก้ว จ.ปทุมธานี · 30°C ⛅`**, **`hAcc=4m` (`MOCK_LOCATION: allow`)** ส่งต่อให้ **Organic Maps / Waze** ทำงานในพื้นหลังได้ทันที + แก้ `GPS ●` จุดสีเขียวคมๆ + หน้าต่าง **`ตัวเช็ค GPS`** กระจกทึบอ่านชัดกลางแดด + `refreshApps()` ใน `onResume()` + ลง **`Organic Maps`** (`app.organicmaps.web` + auto-zoom **`geo:lat,lon?z=16`** จาก `VK-162`) & **`Aurora Store`** (`com.aurora.store`) และเปิด `Notification Access` แล้ว | ✅ เสร็จแล้ว (2026-12-23) |
| **Phase 3** | **Auto พัดลมแอร์ Macro (Opt-in)** — เก็บพิกัดปุ่มแถบแอร์ `160 px` ด้วย `uiautomator dump` + เน้นคุมระดับพัดลม (`เบา/กลาง/แรง/เย็นเร็ว`) คู่เซ็นเซอร์ **`Xiaomi Mijia LYWSD03MMC` BLE (~฿159–฿195)** หรือ **`TEMPer USB` (~฿342–฿456)**, จับคู่ **ELM327 BT** + เก็บ UDS Mode 22 PID เฉพาะ Neta V, Optional `open-headunit` portrait adaptation | 🔄 กำลังทำ |
| **Phase 4** | HTTP MCP Hub (`netav_mcp_http_hub.py`) + **3-tier LLM API Limit Fallback** (`llm_fallback.py`: OpenRouter 4 โมเดล → Gemini → Local MCP Router) + updated `SYSTEM_PROMPT`, **Voice VAD + กรองนอยด์ + คลื่นเสียง 18 แท่ง (`VoiceVadController.kt` + `VoiceWaveformView.kt`, calibration 300ms, cancel 5s, auto-send silence 1.8s / max 10s)**, **Hub Thai TTS (`synthesize_tts_mp3()` + `POST /tts` + `want_tts` + `TtsPlayerHelper.kt` เล่นผ่าน `MediaPlayer` ลบไฟล์ชั่วคราวทันที) + โหมดเงียบปิดเสียง AI ด่วน (`🔇 ปิดเสียง AI` ใน popup & คำสั่งเสียง `"ปิดเสียง AI"`/`"เงียบ"`)**, **Open-Meteo Weather MCP (`get_weather_forecast`) + `WeatherHelper.kt` ต่อท้ายที่อยู่ใต้ตัวนาฬิกา (`31°C ☀️`)**, **เตือนเปิดไฟหน้าเมื่อฝนตกแบบ Read-Only (Cooldown 40 นาที + TTS + `ON/OFF` ใน `SETTING`, ไม่แตะ CAN/BCM)**, **AI/MCP Conversation Log (`[AI/MCP]` + secret masking + กรอง 3 หมวด + ปุ่มคัดลอกใน `SafeDialogs.showLogsDialog`)**, **ปุ่ม `Health Check` ใน `SETTING` (ตรวจ GPS · OBD2/ELM327 BT & 12V/SOH/ΔmV · Weather · Media · FloatingMic · SQLite · MCP Hub `/health` → บันทึก Log)**, **อ่านแจ้งเตือน LINE ล่าสุด (RAM-only, Default `OFF` ใน `SETTING`) + `📍 ส่งพิกัดกลับ` (`ACTION_SEND`, ไม่ใช้ `AccessibilityService`)**, **`POST /backup` (`backups/YYYY-MM-DD/`, max 5 MB) + หน้าเว็บ Hub `GET /` สำหรับ Brave (ลิงก์ Google Drive ไม่ลง GMS)**, **Opt-in `FloatingMicService` (`52dp` translucent draggable bubble, Default: `OFF`)**, แผนถัดไป: **`search_vehicle_manual` (จาก PDF คู่มือ Neta V ใน `manuals/` — ใส่ `.gitignore`)**, **Boot Self-Check เงียบ ๆ**, **Sunrise/Sunset Auto Extra-Dim**, **Speed Alert TTS**, **Long-Drive Break Reminder**, **อัปเกรด `edge-tts` (`th-TH-PremwadeeNeural` / `Niwat`)**, **EV Charger MCP (`Overpass`/`OSRM`)**, **OBD2 TPMS ลมยาง 4 ล้อ (Mode `22` เมื่อเก็บ PID จริง)**, Wake-Word **`"เนต้าวี"` Toggle** (Default: **OFF**), Optional `NetaV Companion` | 🔄 กำลังทำ (แกนหลักเสร็จแล้ว รอเทสต์บนรถ) |

---

## รายการตรวจเมื่อนำโน้ตบุ๊กไปต่อที่รถ Neta V (AI Handoff Checklist)

1. **Pull & เชื่อม ADB:**
   ```powershell
   git pull origin main
   adb connect <IP_จอรถ>:5555
   adb devices
   ```
2. **ติดตั้ง APK ล่าสุด (โหลดจาก GitHub Actions `latest`):**
   ```powershell
   curl.exe -L -o app-debug.apk "https://github.com/jetz001/NetaVluancher/releases/download/latest/app-debug.apk"
   adb install -r app-debug.apk
   ```
3. **ทดสอบ `VK-162 USB GPS` (✅ เสร็จแล้ว 2026-12-23):**
   - `UsbGpsClient.kt` อ่าน USB ตรง + Mock Location Bridge (`MOCK_LOCATION: allow`, **`hAcc=4m`**) ไม่ต้องใช้ `GNSS Commander` แล้ว!
   - ยืนยันขึ้น **`⌖ อ.ลาดหลุมแก้ว จ.ปทุมธานี · 30°C ⛅`** และส่งต่อให้ **`Organic Maps` (`app.organicmaps.web`)** ใช้งานได้จริง!
4. **เก็บพิกัดแถบแอร์ด้านล่าง (`160 px`) สำหรับ Phase 3 Auto-Fan Macro:**
   ```powershell
   adb shell uiautomator dump /sdcard/ui_ac.xml
   adb pull /sdcard/ui_ac.xml headunit_diag/
   ```
5. **ตรวจจับคู่ `ELM327 Bluetooth` (Read-Only):**
   - จับคู่ ELM327 ใน Bluetooth Settings ของรถ (เช็คผ่าน `adb shell dumpsys bluetooth_manager`)
   - ทดสอบปุ่ม **อ่านค่า ELM327 (`AT RV` 12V + latency ms)** ในหน้า `สุขภาพแบต 112 เซลล์ & BCU`
   - ยืนยันค่า `SOH%` / `Cell Delta mV` เทียบกับ `Car Scanner ELM OBD2` (โปรไฟล์ `NETA V / Aya`)
6. **ติดตั้งแผนที่ & ตู้ชาร์จ EV แนะนำ (ไม่ลง GMS เต็มชุด):**
   - **`Waze`** (จราจรสดไทย, ~150 MB, RAM ~250–400 MB) — ส่ง Deep Link `waze://?ll=<lat>,<lon>&navigate=yes` ได้ฟรี
   - **`Organic Maps`** (`app.organicmaps.web` — ✅ ติดตั้งบนรถแล้ว 2026-12-23, OpenStreetMap Offline 100%)
   - **`Aurora Store`** (`com.aurora.store` — ✅ ติดตั้งบนรถแล้ว 2026-12-23)
   - **`PugEV`** (รวมหัวชาร์จว่าง 30+ เครือข่าย 7,200+ สถานีในไทย) — สั่งเสียง **`"หาตู้ชาร์จ" / "pugev"`** เปิดตรงได้เลย (fallback `https://pugev.com`)
   - *(MCP Maps Plugin อนาคต: ต่อ **Overpass API** + **OSRM** ฟรีเพื่อหาตู้ชาร์จ/คำนวณระยะ & แบตคงเหลือ)*
7. **ตรวจ `MediaSession` ของวิทยุหลัก & Brave background play:**
   ```powershell
   adb shell dumpsys media_session
   ```
   - เปิด **Brave → Settings → Media → Background play** และเปิดสิทธิ์ **Notification Access** ให้ `NetaV Media Title Reader`
8. **ทดสอบ Voice VAD + Hub Thai TTS + Open-Meteo + Brave Hub Page + Health Check:**
   - รัน Hub บน PC/Notebook: `cd mcp_harness && py netav_mcp_http_hub.py`
   - เปิด `http://<IP ของ PC>:8765` ใน **Brave** บนรถ → ยืนยันเห็นสถานะ `ONLINE` และลิงก์ `drive.google.com`
   - กดปุ่มพูดใน Launcher → ถาม `"ฝนจะตกไหม"` หรือ `"เช็คจีพีเอส"` → ยืนยันเห็นคลื่นเสียง, ส่งอัตโนมัติหลังเงียบ 1.8s, และ**อ่านคำตอบภาษาไทยออกลำโพงรถ**
   - กด **`SETTING → ตรวจสุขภาพระบบ (Health Check)`** → ยืนยันขึ้น `GOOD` และมีบันทึก `[AI/MCP]` + `HealthCheck=` ใน **`ดู Log / Crash`**
9. **บันทึกผลลัพธ์กลับเข้าไฟล์นี้แล้ว `git commit` + `git push origin main`** เพื่อให้เครื่องหลักดึงความจำต่อได้ทันที!

---

## จุด CC / ความปลอดภัยหลัก (ห้ามละเมิด)

- รายละเอียดเต็ม: [docs/SAFETY_BOUNDARIES.md](SAFETY_BOUNDARIES.md)
- **ห้าม** เขียน/ส่งคำสั่งเข้า CAN bus / ECU ขับขี่ / BCM (บล็อก UDS `10/11/14/27/2E/2F/31/34/36/3D`; ไฟหน้าใช้การ **แจ้งเตือน + TTS เท่านั้น**)
- **ห้าม** ปิด/ลบ OEM Launcher, กล้องถอยหลัง, หรือแถบแอร์
- **ห้าม** ฝัง API Key ในโค้ดหรือ push ขึ้น GitHub
- **Voice & TTS Temp Audio:** `cacheDir/netav_ptt.m4a` (max 10s, ~40 KB) ถูกลบใน `finally {}` หลังส่ง API ทุกครั้ง; `cacheDir/netav_tts_reply.mp3` ถูกลบทันทีหลังเล่นจบ/ปิด popup (`TtsPlayerHelper.stop()`)
- **Storage:** SQLite (~1.2 MB/ปี บนพื้นที่ว่าง `48 GB`) — **ไม่ต้องใช้ Embedding / Vector DB**
- **Developer Mode Warning:** ห้ามต่อ Wi-Fi สาธารณะขณะเปิด Wireless ADB
- **Coexist Mode:** ไม่มี `CATEGORY_HOME`, `BIND_ACCESSIBILITY_SERVICE`, `RECEIVE_BOOT_COMPLETED`, `android.uid.system` ใน Core v1–v2 (`SYSTEM_ALERT_WINDOW` ใช้เฉพาะ **`FloatingMicService`** แบบ **opt-in Default: OFF** เท่านั้น — ถ้ารีบูตแล้วสิทธิ์หลุดรัน `adb shell appops set com.netav.safelauncher SYSTEM_ALERT_WINDOW allow`)
- **GMS / Google Drive:** ไม่ลง GMS ตัวเต็มบนจอรถเพื่อกัน ROM รวน — ใช้ **`Brave`** เข้าเว็บ `drive.google.com` หรือ sync ผ่าน **Hub (`POST /backup`)** (หากต้องการล็อกอิน YouTube เท่านั้นใช้ `microG` ตัวเล็กแยกต่างหาก)
