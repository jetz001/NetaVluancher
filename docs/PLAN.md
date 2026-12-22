# แผนพัฒนา Neta V Coexist Safe Launcher (`.apk`) — 3 เฟส

## เป้าหมาย

สร้าง **`NetaV Launcher`** (`com.netav.safelauncher`) สำหรับจอ **Neta V** (Android 10 แนวตั้ง 14.6 นิ้ว, Hozon OEM framework) โดยเน้น:
1. **กันปัญหา Framework รวน** — ไม่ซ้อนแถบแอร์, ไม่กระพริบ, ไม่เด้งหาย
2. **UX/UI โล่งอ่านง่ายแบบ EV Cockpit** — ไม่รกตาตอนขับ ปุ่มใหญ่ (`≥ 52–68dp`) ใช้ธีมมืด Deep Obsidian + Dark Slate + ภาพกราฟิก EV และ Canvas gauges เบา ๆ
3. **ใช้งานจริงของคนขับ** — Maps + Wi-Fi แชร์เน็ต, ตัวเช็ค GPS จริง, Extra-Dim 0–80%, ค่าไฟ/kWh หลายเรท, สุขภาพแบต 12V / HV 112 เซลล์ (`1P112S` เขียว-เหลือง-แดง) & BCU, และทางลัด AA/CarPlay & Sport/Regen

## Architecture

```mermaid
flowchart TD
    subgraph HU["Neta V Head Unit (Android 10, Portrait 14.6 in)"]
        OEM["OEM Stock Launcher & Vehicle Settings"]
        CLM["OEM Climate Control Overlay (Bottom)"]
        SAFE["NetaV Safe Launcher (Coexist APK)\nNo CATEGORY_HOME • SingleTask • Extra-Dim 0-80%"]
        MAPS["Maps App + Wi-Fi Hotspot"]
        AA["Android Auto (open-headunit / HUR)"]
        CP["Apple CarPlay (AutoKit / Zlink)"]
        CS["Car Scanner ELM OBD2"]
        OBD["ELM327 Bluetooth OBD2 (Phase 2)"]
    end

    SAFE --> MAPS
    SAFE --> AA
    SAFE --> CP
    SAFE --> CS
    SAFE --> OEM
    SAFE -.-> OBD
    CLM -.->|"Bottom Safe Margin (dp)"| SAFE
```

## เฟสการพัฒนา

### Phase 0: Head Unit Diagnostics (เสร็จแล้ว)
- `scripts/collect_headunit_diag.ps1`: สคริปต์ read-only เก็บ `wm size`, `wm density`, `dumpsys window windows`, `dumpsys location`, `pm list packages`, `logcat -d -b crash`

### Phase 1: Coexist Safe Launcher Core (เสร็จแล้ว)
- **Framework safety:** ไม่มี `CATEGORY_HOME`, `SYSTEM_ALERT_WINDOW`, `ACCESSIBILITY_SERVICE`, `RECEIVE_BOOT_COMPLETED`, `android.uid.system`
- **Custom Canvas & Visuals:** `SpeedArcGaugeView`, `BatteryCellMatrixView` (112 เซลล์ เขียว/เหลือง/แดง), `EfficiencyTrendView`, ชุด vector icons, และภาพ `ev_hero_car.png` / `app_icon_netav.png`
- **GPS Checker จริง:** `GpsSpeedHelper` + `dialog_gps_check.xml` (`GnssStatus`, Providers, Lat/Lon, accuracy, สรุป 3 สี)
- **Extra-Dim (0–80%):** dark filter ภายในหน้า Launcher
- **EV Efficiency & Tariff:** เรทค่าไฟบ้านปกติ / TOU Off-Peak / ตู้ DC / กำหนดเอง, ความจุแบต default `38.5 kWh`, สลับหน่วย `km/kWh`, `kWh/km`, `kWh/100km`, `Wh/km`, และ `บาท/กม.`
- **Battery Health & BCU:** ประเมินแรงดัน 12V, HV SOH %, Delta mV, BCU latency (ms), Cell Matrix 112 เซลล์ (วาง CSV / โหมด `[ตัวอย่าง]`), และปุ่มลัดเปิด `Car Scanner ELM OBD2`

### Phase 2: Extensions (ดราฟและ Build แล้ว — รอทดสอบกับรถจริง)
- **Media Control Bar (`MediaControlHelper.kt`):** ปุ่ม `Prev / Play-Pause / Next` ผ่าน `AudioManager.dispatchMediaKeyEvent` (ไม่ต้องขอ `NotificationListenerService`)
- **ELM327 Bluetooth (SPP, Read-Only) (`Elm327BluetoothClient.kt`, `Elm327Parser.kt`):** ดึง `AT RV` (12V), วัด response latency (`ms`), มี read-only guard บล็อกคำสั่งเขียน/รีเซ็ต และ parser UDS Mode 22 พร้อม unit tests (`Elm327ParserTest.kt`)

### Phase 3: Experimental / Opt-in (หลังเฟส 1–2 นิ่งบนรถจริง)
- **Accessibility Macro (เปิด-ปิดได้):** Auto Fan/AC ตามเวลา และ Sport/Normal + Regen Level
- **Optional `open-headunit` Adaptation:** ปรับ safe margin หลบแถบแอร์ Neta V
- **Optional System-Wide Extra-Dim:** หรี่แสงข้ามแอปอื่น พร้อมคำเตือนชัดเจนก่อนเปิด
