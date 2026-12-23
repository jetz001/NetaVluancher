# NetaV Safe Launcher — Detailed AI Handoff Specification & Timeline

> **บังคับอ่านก่อนลงมือ (สำหรับ AI / Antigravity บนโน้ตบุ๊กเครื่องที่เอาไปที่รถ):**
> 1. อ่านไฟล์นี้ให้จบ + [docs/SAFETY_BOUNDARIES.md](SAFETY_BOUNDARIES.md) ก่อนแก้ไขโค้ดใด ๆ
> 2. **ห้ามตีความกว้าง / ห้ามรื้อ UI หรือฟีเจอร์ที่ทำงานผ่านบนรถแล้ว** — แก้เฉพาะจุดที่อยู่ในขอบเขต (Strict Scope) ด้านล่างเท่านั้น
> 3. **ห้าม build Gradle ในเครื่องซ้ำ** — เมื่อ `git push origin main` แล้ว **GitHub Actions** จะรัน Manifest Safety Check → `./gradlew testDebugUnitTest assembleDebug --no-daemon` → อัปเดต APK ถาวรที่:
>    `https://github.com/jetz001/NetaVluancher/releases/download/latest/app-debug.apk`
> 4. **ห้าม commit / push:** `__pycache__/`, `*.pyc`, `backups/`, `headunit_diag/`, `manuals/`, `*.pdf`, `*.jks`, `*.keystore`, หรือ API Key/Token ใด ๆ

---

## 1. สเปกฮาร์ดแวร์จริงที่ยืนยันแล้ว (Verified — ห้ามเดาใหม่)

| รายการ | ค่าที่ตรวจจริงบนรถ |
|---|---|
| **Head Unit Board / OS** | `alps / ac8257_demo`, **Android 9 (API 28)**, `arm64-v8a` |
| **Storage ว่าง** | `48 GB / 53 GB` (SQLite 4 ตารางใช้ ~`1.2 MB/ปี` → **ห้ามเพิ่ม Vector DB / Embedding**) |
| **Display** | `1080 × 1920 px` (Portrait), `240 dpi` |
| **OEM System Bars** | แถบบน `252 px`, แถบแอร์ด้านล่าง `160 px` → Launcher margin **`12 / 12 dp`** พอดีไม่ทับ |
| **Brightness** | ลด hardware brightness ไว้ที่ `10 / 255` + Extra-Dim ในแอป (`0–80%`) |
| **GPS เดิมของรถ** | **ไม่มี `gps_drv` / `mnld` / `/dev/*gps*`** |
| **GPS ที่ติดตั้งจริงแล้ว** | **`VK-162 USB GPS Dongle`** (`u-blox 7`, `VID 0x1546 = 5446`, `PID 0x01a7 = 423`, NMEA 0183 @ 9600 bps) — **ทำงานผ่านแล้ว `hAcc=4m`** |
| **Google Services** | **ไม่มี GMS / ไม่มี Google Voice / ไม่มี Google TTS / ไม่มี Native Android Auto** |
| **Offline Whisper บน AC8257** | ช้าเกินไป (`61.6s` slow / `20.1s` fast) → **ห้ามกลับไปใช้ offline Whisper บนจอรถ** ใช้ PTT สั้น →ส่ง Hub/API |
| **แอปที่ลงจริงบนรถแล้ว (2026-12-23)** | `com.netav.safelauncher`, **`app.organicmaps.web`** (Organic Maps), **`com.aurora.store`** (Aurora Store), เปิด **`Notification Access`** ให้ `MediaSessionListenerService` แล้ว |
| **สถานะ Wireless ADB** | **ห้ามต่อ Wi-Fi สาธารณะ** ขณะเปิด Wireless ADB |

---

## 2. ไทม์ไลน์รวม & สถานะแต่ละเฟส (Detailed Roadmap & Milestone Log)

```mermaid
flowchart LR
    P0["Phase 0: Done\nADB Diag Script"] --> P1["Phase 1: Done\nZen Glass UI + Settings 4 หมวด\nSafety Boundaries"]
    P1 --> P2["Phase 2: Done\nSQLite 4 ตาราง + MCP 13 tools\nGitHub Actions CI"]
    P2 --> G["Testing Gate: Done\n2026-12-22\nAndroid 9 / ไม่มี gps_drv"]
    G --> VK["VK-162 Live: Done\n2026-12-23\nUsbGpsClient hAcc=4m"]
    VK --> FIX["Auto-Trip & Maps Fix: Done\n2026-12-23\ngeo:z=16 + LINE + Health Check"]
    FIX --> NOW["NOW: Task A\nเทสต์ APK ล่าสุดบนรถจริง\n(Auto-Trip/Maps/TTS/Hub)"]
    NOW --> P3["WAIT GADGET: Task B & C\nELM327 BT / TPMS Mode 22\nTemp Sensor + AC 160px"]
    P3 --> V1["v1.0 Complete\nFull EV + Read-Only OBD2\n+ Auto Fan Macro"]
```

| เฟส / วันที่ | รายละเอียดสิ่งที่ทำ | หลักฐาน / Commit สำคัญ | สถานะ |
|---|---|---|---|
| **Phase 0** | สคริปต์อ่านสเปกจอรถแบบ Read-Only (`scripts/collect_headunit_diag.ps1`) | `wm size`, `dumpsys location`, `logcat` | ✅ เสร็จแล้ว |
| **Phase 1** | Coexist Safe Launcher (`minSdk 26`, `targetSdk 29`), Zen Glass + Neta V X-Ray Hero, Extra-Dim `0–80%`, EV Efficiency, แบต 12V & `1P112S`, `Waze`/`Organic Maps`/`Brave`/`Kiwi`/`PugEV`/`LINE`, `SETTING` 4 หมวด (`ScrollView`) รวม `API Key` + `Health Check` + `Log/Crash` | `b9e995d`, `c738acf`, `5141f38`, `718fd81` | ✅ เสร็จแล้ว |
| **Phase 2** | `MediaSessionListenerService` (ชื่อเพลงสดจาก Brave/Spotify/Radio), ELM327 Read-Only guard, SQLite 4 ตาราง (`NetaVDatabaseHelper.kt`), `LiveTripTracker.kt`, **MCP Harness 13 tools (`12/12` tests)**, GitHub Actions CI (`latest/app-debug.apk`) | `89a5a17`, `7d4cfb2`, `22c968c` | ✅ เสร็จแล้ว |
| **Testing Gate** (`2026-12-22`) | ตรวจจอ Neta V จริง: `ac8257_demo`, Android 9, `1080×1920`, `240 dpi`, top `252px` / AC `160px`, ว่าง `48/53 GB`, ไม่มี `gps_drv`/GMS/AA | `e0da3b7` | ✅ ผ่านบนรถจริง |
| **VK-162 Live** (`2026-12-23`) | `UsbGpsClient.kt` (pure `UsbManager` + Mock Location Bridge `hAcc=4m`), ล็อกจริง **`⌖ อ.ลาดหลุมแก้ว จ.ปทุมธานี · 30°C ⛅`**, ลง `Organic Maps` (`app.organicmaps.web`) + `Aurora Store` + เปิด `Notification Access` | `196c563`, `db20778` | ✅ ผ่านบนรถจริง |
| **Phase 4 Core** (`2026-12-23`) | Voice VAD + Waveform 18 แท่ง, **Hub Thai TTS (`POST /tts` + `TtsPlayerHelper`) + Mute AI ด่วน**, Open-Meteo + **เตือนไฟหน้าฝนตก (40m cooldown, Read-Only)**, `POST /backup` + หน้า `GET /` สำหรับ Brave, **AI/MCP Log + Masking + Filter + Copy**, **Health Check (รวม OBD2 BT & battery snapshot)**, **LINE Reader (RAM-only, Default `OFF`) + `📍 ส่งพิกัดกลับ`**, **Auto-Trip เริ่มอัตโนมัติ + `SETTING` toggle**, **`Organic Maps` auto-zoom (`geo:lat,lon?z=16`)** | `56ca931`, `22c968c`, `a88d8bb`, `c279bd0`, `8e78dbd`, `dd4aae0`, `110a160`, `74f7160`, `0eeb121`, `81b5a9b` | ✅ โค้ดครบ / ⏳ รอเทสต์บนรถ (**Task A**) |
| **Phase 3 (Wait Gadget)** | **Task B:** `ELM327 Bluetooth` (Mode `22` Read-Only: `12V`, `SOH%`, `ΔmV`, `TPMS` 4 ล้อ) · **Task C:** `uiautomator dump` แถบแอร์ `160px` + Auto พัดลมแอร์คู่เซ็นเซอร์อุณหภูมิ (`Mijia BLE` หรือ `TEMPer USB`) | รอของ + ข้อมูลจริงจากรถ | ⏳ รอ Gadget 2 ตัว |
| **Backlog (Optional)** | `search_vehicle_manual` (`manuals/*.pdf`), `edge-tts`, Boot Self-Check, Sunrise/Sunset dim, Speed Alert TTS, Break Reminder, Overpass/OSRM EV Charger, Wake-Word `"เนต้าวี"` (Default `OFF`), `NetaV Companion` | **ห้ามทำจนกว่าผู้ใช้จะสั่ง** | 📋 Backlog |

---

## 3. แผนที่ไฟล์สำคัญ & พฤติกรรมที่ทำงานอยู่แล้ว (ห้ามเขียนทับโดยไม่จำเป็น)

### 3.1 Android Launcher (`launcher/app/src/main/java/com/netav/safelauncher/`)

| ไฟล์ | หน้าที่ปัจจุบัน (Verified Behavior) |
|---|---|
| `util/UsbGpsClient.kt` | Pure Android `UsbManager` CDC-ACM reader สำหรับ `VK-162` + **built-in Mock Location Bridge** (`addTestProvider`, `MOCK_LOCATION: allow`, **ไม่ใช้ root**) — ล็อกดาวเทียมจริง **`⌖ อ.ลาดหลุมแก้ว จ.ปทุมธานี · 30°C ⛅`**, **`hAcc=4m`** |
| `util/NmeaParser.kt` | Parse `$GPRMC`/`$GNRMC`/`$GPGGA`/`$GNGGA` + unit test |
| `util/ReverseGeocoder.kt` | OSM Nominatim ฟรี ภาษาไทย ย่อ **`ต./อ./จ.` / `กทม.`**, throttle ≥20s / ≥150m, fallback `⌖ ไม่สามารถใช้งาน GPS` |
| `util/WeatherHelper.kt` | Open-Meteo ฟรี (ไม่ใช้ API key), throttle ≥10 นาที / ≥2 กม., คืน `WeatherStatus(badge, isRaining, weatherCode)`, เช็ก `isRainWeatherCode()` |
| `data/AppRepository.kt` | `MAPS_CANDIDATES` รวม **`app.organicmaps.web`** และ `app.organicmaps`; **`safeOpenMapsAtLocation()`** เปิด `geo:lat,lon?z=16` ให้ **Organic Maps / OsmAnd / Google Maps** ซูมเข้าตำแหน่งรถทันที; รองรับ `Brave` / `Kiwi`, `PugEV` / `PlugShare`, `LINE` (`jp.naver.line.android`), `Waze` deep link |
| `util/LiveTripTracker.kt` | Pure-Kotlin trip accumulator + Quality-Filter (`< 0.3 กม.`) + checkpoint |
| `data/NetaVDatabaseHelper.kt` | SQLite 4 ตาราง: `trips`, `charging_sessions`, `battery_health_logs`, `maintenance_logs` + `migrateFromPrefsIfEmpty` + `exportTripsCsv` |
| `util/VoiceRecorderHelper.kt` | `VOICE_RECOGNITION` (fallback `MIC`) + `getMaxAmplitude()`, เขียนทับไฟล์เดียว `cacheDir/netav_ptt.m4a` (max 10s, ~40 KB) |
| `util/VoiceVadController.kt` + `ui/VoiceWaveformView.kt` | Calibrate ambient noise `300ms`, cancel ไม่มีเสียงพูด `5s`, auto-send หลังเงียบ `1.8s`, max `10s`, กราฟคลื่นเสียง 18 แท่ง |
| `util/TtsPlayerHelper.kt` | เล่น MP3 ภาษาไทยจาก Hub ผ่าน `MediaPlayer` (`USAGE_ASSISTANCE_NAVIGATION_GUIDANCE`), เขียนทับ `cacheDir/netav_tts_reply.mp3` และ**ลบทิ้งทันที**หลังเล่นจบ / กดปิด / `onDestroy()` |
| `util/McpHubClient.kt` | `sendQuery(..., wantTts)`, `sendAudio(..., wantTts)` (ลบ `audioFile` ใน `finally {}`), `requestTts()` (`POST /tts`), `checkHealth()` (`GET /health`) |
| `util/VoiceCommandRouter.kt` | คำสั่งเสียงภาษาไทย: Maps, WiFi, Battery, Efficiency, GPS, Dim, Sport/Regen, AA, CarPlay, YouTube, Brave/Kiwi, Maintenance, PugEV, LINE, **`READ_LINE_MESSAGES`** (`"มีไลน์"`/`"ไลน์เข้า"`/`"เขาไลน์ว่าอะไร"`), **`SHARE_LOCATION_LINE`** (`"ส่งพิกัด"`/`"ส่งตำแหน่ง"`), **`MUTE_AI_TTS`** (`"ปิดเสียง ai"`/`"เงียบ"`), **`UNMUTE_AI_TTS`** (`"เปิดเสียง ai"`), Media controls |
| `service/MediaSessionListenerService.kt` | อ่านชื่อเพลง/คลิปสดจาก Brave YouTube / Spotify / Radio + **`onNotificationPosted()` ดักเฉพาะ `jp.naver.line.android`** เก็บ **RAM เท่านั้น สูงสุด 8 ข้อความ** (`lineReaderEnabled` **Default: `OFF`**) |
| `service/FloatingMicService.kt` | ปุ่มไมค์ลอย `52dp` translucent draggable (**opt-in Default: `OFF`**, ใช้ `SYSTEM_ALERT_WINDOW` เฉพาะบริการนี้เท่านั้น) |
| `util/CrashLogger.kt` | `[INFO]`/`[WARN]`/`[FATAL]`/`[AI/MCP]`, **auto-mask `Bearer`/`sk-`/`AIza` → `***`**, กรอง 3 หมวด (`ALL`, `AI/MCP`, `ERR`), ใหม่สุดอยู่บน |
| `ui/SafeDialogs.kt` | หน้าต่าง **`ตัวเช็ค GPS`** กระจกทึบ (`dialog_gps_check.xml`), **`showLogsDialog()`** มีปุ่มกรอง 3 หมวด + **`คัดลอก`**, Dialogs ค่าไฟ/แบต/API Key/Maintenance |
| `data/SafeLauncherPrefs.kt` | SharedPreferences รวม flags ทั้งหมด: `ttsReplyEnabled` (ON), `weatherBadgeEnabled` (ON), `rainHeadlightAlertEnabled` (ON), `autoTripEnabled` (ON), `monthlyCostEnabled` (ON), `batteryAlertEnabled` (ON), `rangeChargerEnabled` (ON), `chargeDimEnabled` (OFF), `floatingMicEnabled` (OFF), `lineReaderEnabled` (OFF), `wakeWordEnabled` (OFF) |
| `MainActivity.kt` | Wire ทุกฟีเจอร์หลัก: **`maybeAutoStartTrip()`** (เริ่มเองทันทีที่ได้ GPS/`VK-162` fix + Toast `"🚗 เริ่มบันทึกทริปอัตโนมัติแล้ว (VK-162)"` + กันเปิดทับด้วย `userStoppedTripThisSession`), **`maybeNotifyRainHeadlight()`** (cooldown 40 นาที + TTS Read-Only), **`runHealthCheck()`** (GPS, OBD2 BT & battery snapshot, Weather, Media Title, AI TTS, Floating Mic, SQLite DB, MCP Hub `/health`), **`showRecentLineMessagesDialog()`**, **`shareCurrentLocationToLine()`**, **`refreshApps()`** ใน `onResume()`, ปุ่ม **`🔇 ปิดเสียง AI`** / **`🔊 เปิดเสียง AI`** ใน popup คำตอบ AI/MCP |
| `res/layout/dialog_app_settings.xml` | `ScrollView` จัด **4 หมวดหมู่ชัดเจน**: (1) หน้าจอ & การใช้งาน, (2) เสียง & AI / MCP, (3) ข้อมูลรถ & พลังงาน EV, (4) ระบบ & ตรวจสอบ (รวม `API Key`, `Health Check`, `Log/Crash` — `btnLogs` หน้าหลักถูกซ่อน `gone`) |

### 3.2 Python Read-Only MCP Harness (`mcp_harness/`)

| ไฟล์ | หน้าที่ปัจจุบัน (Verified: `11/11` unit tests pass) |
|---|---|
| `netav_mcp_server.py` | MCP JSON-RPC 2.0 over stdio, **13 read-only tools** (รวม `reverse_geocode_location`, `get_weather_forecast`, `check/set_floating_mic_overlay`, `open_car_app` allowlist มี `"line"`, `"radio"`) |
| `netav_mcp_http_hub.py` | Pure stdlib HTTP Hub (port `8765`, optional `NETAV_HUB_TOKEN`): `GET /` (หน้า Brave status + ลิงก์ `drive.google.com` ไม่ต้องลง GMS), `GET /health`, `GET /tools`, `POST /`, `POST /voice`, **`POST /tts`** (`synthesize_tts_mp3()`, max 200 chars, pure stdlib Google Translate TTS), **`POST /backup`** (`backups/YYYY-MM-DD/`, max 5 MB, sanitize filename) |
| `llm_fallback.py` | **Single-Key Auto-Discover + Multi-Tier AI Fallback**: (1) **NVIDIA NIM (`NVIDIA_API_KEY`)** Auto-Discover `/v1/models` (cache 6 ชม., เลือก `qwen/qwen4-35b-a3b` → `nemotron-3.5-lightning-30b-a3b` → `nemotron-3.5-bolt-e4b`) → (2) OpenRouter 4 free models → (3) Gemini (`GEMINI_API_KEY`) → (4) Local deterministic MCP router |
| `test_netav_mcp.py` | Unit tests: `py -m unittest -v test_netav_mcp.py` (**12/12 OK**) |

---

## 4. งานที่เหลือแบบเจาะจงขอบเขต (Strict Execution Checklist — ห้ามทำเกินสั่ง)

### Task A: ทดสอบ APK ล่าสุดบนรถ Neta V จริง (ทำก่อนอย่างแรก!)
1. ดึงโค้ด & ติดตั้ง APK ล่าสุด:
   ```powershell
   git pull origin main
   adb connect <IP_จอรถ>:5555
   curl.exe -L -o app-debug.apk "https://github.com/jetz001/NetaVluancher/releases/download/latest/app-debug.apk"
   adb install -r app-debug.apk
   ```
2. **เกณฑ์ผ่าน (Acceptance Criteria — บันทึกผลแต่ละข้อกลับมาในไฟล์นี้):**
   - [ ] **VK-162 Auto-Trip:** เปิดแอปเมื่อมี `VK-162` fix → ต้องขึ้น Toast **`🚗 เริ่มบันทึกทริปอัตโนมัติแล้ว (VK-162)`** และใน `ดู Log / Crash` ต้องมีบรรทัด `Auto-Trip started via VK-162` (ถ้ากดจบทริปเอง ต้องไม่เด้งเริ่มใหม่ทับ)
   - [ ] **Organic Maps Auto-Zoom:** แตะปุ่ม `แผนที่ Maps` ขณะมี `VK-162` fix → ต้องเปิด `app.organicmaps.web` และ**ซูมเข้าตำแหน่งรถ (`z=16`)** ไม่ใช่มองเห็นทั้งทวีป *(อย่าลืมตรวจว่าโหลดแผนที่ `Thailand` ออฟไลน์ในแอปแล้วหรือยัง)*
   - [ ] **Health Check:** แตะ `SETTING → ตรวจสุขภาพระบบ (Health Check)` → ต้องขึ้น `GPS: GOOD`, `SQLite DB: GOOD`, `Media Title: GOOD`, และมี `HealthCheck=` ใน Log
   - [ ] **MCP Hub + Thai TTS + Brave:** รันบนโน้ตบุ๊ก `cd mcp_harness && py netav_mcp_http_hub.py` → ตั้ง URL ใน `SETTING → API Key / โมเดล / MCP Hub` → ถาม `"ฝนจะตกไหม"` → ต้องเห็นคลื่นเสียง, ส่งอัตโนมัติหลังเงียบ `1.8s`, ได้คำตอบ + **อ่านออกลำโพงรถ**, และกด `🔇 ปิดเสียง AI` หยุดพูดได้ทันที
   - [ ] **AI/MCP Log:** เปิด `SETTING → ดู Log / Crash` → กดกรอง `AI / MCP` ต้องเห็น `[AI/MCP]` (`→` / `←`, `ms`, `tts=`) และ**ห้ามเห็น API Key จริง**
   - [ ] **LINE Reader (Optional):** เปิด `SETTING → อ่านแจ้งเตือน LINE ล่าสุด` → ลองพูด `"มีไลน์เข้าไหม"` และ `"ส่งพิกัด"` → ต้องเปิด `ACTION_SEND` ไป LINE พร้อม `ต./อ./จ.` + ลิงก์ Maps
   - [ ] **Rain Headlight Reminder:** ตรวจว่าทำงานเฉพาะแจ้งเตือน + TTS (ห้ามแตะ BCM/CAN)

### Task B: เมื่อได้ Gadget #1 — `ELM327 Bluetooth` (OBD2 Read-Only ONLY)
- **ขอบเขต:** อ่านอย่างเดียวด้วย `AT RV` และ UDS Mode **`22`** เท่านั้น
- **ห้ามเด็ดขาด:** ส่งคำสั่ง UDS `10`, `11`, `14`, `27`, `2E`, `2F`, `31`, `34`, `36`, `3D` หรือเขียนค่าใด ๆ เข้า CAN/ECU/BCM
- **ขั้นตอน:**
  1. จับคู่ ELM327 BT ใน Bluetooth Settings ของรถ → ตรวจด้วย `adb shell dumpsys bluetooth_manager`
  2. เปิด `Car Scanner ELM OBD2` (โปรไฟล์ `NETA V / Aya`) เพื่อจด DID/PID ที่กล่องรถตอบจริง ได้แก่: `12V`, `SOC%`, `SOH%`, `Cell voltages (112 cells / ΔmV)`, `HV temp`, และ **`TPMS` ลมยาง/อุณหภูมิ 4 ล้อ**
  3. ผูกเฉพาะ PID ที่ยืนยันผลจริงแล้วเข้า `obd/Elm327Parser.kt` + `obd/Elm327BluetoothClient.kt` + แสดงผลใน `MainActivity.runHealthCheck()` (บรรทัด `OBD2 Data`)

### Task C: เมื่อได้ Gadget #2 — เซ็นเซอร์อุณหภูมิ & แถบแอร์ `160 px` (Phase 3)
- **ขอบเขต:** เก็บพิกัดจริงก่อน — **ห้ามเดาพิกัดปุ่มแอร์**
- **ขั้นตอน:**
  1. เก็บ XML layout แถบแอร์ด้านล่าง (`160 px`):
     ```powershell
     adb shell uiautomator dump /sdcard/ui_ac.xml
     adb pull /sdcard/ui_ac.xml headunit_diag/
     ```
  2. จดพิกัด `bounds` ของปุ่มเพิ่ม/ลดพัดลมแอร์ (`เบา/กลาง/แรง/เย็นเร็ว`) เก็บไว้ในไฟล์เอกสาร (ไม่ commit `headunit_diag/`)
  3. **รอผู้ใช้ยืนยันรุ่นเซ็นเซอร์ก่อนเขียนโค้ด:** `Xiaomi Mijia LYWSD03MMC` (BLE ~฿159–฿195) หรือ `TEMPer USB` (~฿342–฿456)

### Task D: Backlog ในอนาคต (**ห้ามลงมือทำเองจนกว่าผู้ใช้จะสั่ง**)
- **In-app Update ใน `SETTING → ระบบ & ตรวจสอบ`:** ดาวน์โหลด `latest/app-debug.apk` (~5.5 MB) จาก GitHub Releases ตรงบนจอรถแล้วเปิด installer (`ACTION_VIEW`) ไม่ต้องต่อ ADB ทุกครั้ง
- `search_vehicle_manual(query)` บน MCP Hub (ค้นจากไฟล์ PDF คู่มือ Neta V ใน `d:\DEV\NetaV\manuals\` — อยู่ใน `.gitignore`, ห้าม commit PDF ลิขสิทธิ์)
- อัปเกรด `synthesize_tts_mp3()` เป็น `edge-tts` (`th-TH-PremwadeeNeural` / `th-TH-NiwatNeural`) เป็นตัวหลัก + `translate_tts` fallback
- Boot Self-Check เงียบ ๆ (Default `OFF`)
- Sunrise/Sunset Auto Extra-Dim จาก `Open-Meteo`
- Speed Alert TTS & Long-Drive Break Reminder
- EV Charger MCP (`Overpass` + `OSRM`) เทียบระยะทางจริงกับแบตคงเหลือ
- Wake-Word `"เนต้าวี"` Toggle (Default `OFF`)
- `NetaV Companion` ฝั่งมือถือ

---

## 5. กฎเหล็กห้ามละเมิด (Non-Negotiable CC / Safety Boundaries)

1. รายละเอียดเต็ม: [docs/SAFETY_BOUNDARIES.md](SAFETY_BOUNDARIES.md)
2. **ห้ามเขียน/ส่งคำสั่งเข้า CAN bus / ECU ขับขี่ / BCM** — รวมไฟหน้ารถ (ใช้ **แจ้งเตือน + TTS เท่านั้น**)
3. **ห้ามปิด/ลบ** OEM Launcher, กล้องถอยหลัง, หรือแถบแอร์ `160 px`
4. **ห้ามใส่สิทธิ์ต้องห้ามใน Manifest:** `CATEGORY_HOME`, `BIND_ACCESSIBILITY_SERVICE`, `RECEIVE_BOOT_COMPLETED`, `android.uid.system` (`SYSTEM_ALERT_WINDOW` ใช้ได้เฉพาะ `FloatingMicService` แบบ opt-in Default `OFF` เท่านั้น)
5. **ห้ามลง GMS ตัวเต็มบนจอรถ** (กัน ROM รวน) — ใช้ `Brave` หรือ `POST /backup` ฝั่ง Hub แทน
6. **ห้ามเก็บเสียง/ข้อความ LINE ลงดิสก์:** `netav_ptt.m4a` และ `netav_tts_reply.mp3` ลบทันทีหลังใช้; ข้อความ LINE อยู่ใน RAM เท่านั้น (Default `OFF`)
7. **ห้ามแก้โค้ดที่ไม่ได้อยู่ใน Task ที่ผู้ใช้สั่ง** — เมื่อเทสต์บนรถจบแต่ละรอบ ให้บันทึกผลจริง (`PASS`/`FAIL` + ค่าที่ได้จริง) ลงหัวข้อ **Task A/B/C** ของไฟล์นี้แล้ว `git commit` + `git push origin main`
