# NetaV Launcher (`com.netav.safelauncher`)

Safe, lightweight, flicker-free **Coexist EV Cockpit Launcher (`.apk`)** built specifically for **Neta V** (Android 10, 14.6" portrait head unit, Hozon OEM framework).

<p align="center">
  <img src="launcher/app/src/main/res/drawable-nodpi/app_icon_netav.png" width="96" alt="NetaV Launcher Icon" />
</p>
<p align="center">
  <img src="launcher/app/src/main/res/drawable-nodpi/ev_hero_car.png" width="640" alt="NetaV Cockpit Hero" />
</p>

## จุดเด่นและการกันปัญหา Framework ของ Neta V

ออกแบบมาเพื่อลดอาการ **แสดงผลซ้อนกัน / กระพริบ / เด้งหาย** บนจอรถจริง:
- **Coexist Mode (v1):** **ไม่ประกาศ `CATEGORY_HOME`** และไม่ปิด/ไม่ลบ Launcher โรงงาน
- **Zero risky permissions:** ไม่ใช้ `SYSTEM_ALERT_WINDOW`, `BIND_ACCESSIBILITY_SERVICE`, `RECEIVE_BOOT_COMPLETED`, หรือ `android.uid.system`
- **Anti-overlap:** พื้นหลังทึบ Deep Obsidian (`#0B0F17`) + ปรับ **Top/Bottom/Side Safe Margin** หลบแถบแอร์ด้านล่างได้ทันที
- **Anti-flicker:** `launchMode="singleTask"`, ใส่ `configChanges` ครบชุด, ปิด `RecyclerView` item animation, ใช้ Native XML Views + Canvas (ไม่ใช้ blur/Compose)
- **Anti-crash:** ย่อ/cache ไอคอนแอป, ดัก `try/catch` ทุก Intent, และมี **Crash & Event Log Viewer** ในแอป

## ฟีเจอร์ใน Phase 1 (พร้อมใช้งานใน repo นี้)

- **Hero Cockpit Header:** ภาพ EV โทนมืด + นาฬิกา/วันที่ + **`SpeedArcGaugeView`** เกจวงแหวนความเร็ว GPS
- **ตัวเช็ค GPS ใช้งานได้จริง (`GpsSpeedHelper`):** แตะเกจความเร็วเพื่อตรวจสิทธิ์ Location, Providers, ดาวเทียมจริง (`GnssStatus`), `dB-Hz`, พิกัด `Lat/Lon`, ความแม่นยำ และสรุปผล 3 สี (🟢/🟡/🔴)
- **Maps + Wi-Fi / แชร์เน็ต:** แถวบนสุด (เน้นลงแอปแผนที่ตรง + แชร์เน็ตจากมือถือ)
- **Android Auto / Apple CarPlay (สำรอง):** ตรวจจับ `open-headunit` / `HUR` / `AutoKit` / `Zlink` / `CarLink` อัตโนมัติ (กดค้างเพื่อเลือกผูกแอปเอง)
- **Extra-Dim (หรี่แสงพิเศษ 0–80%):** Software dark filter ภายในหน้า Launcher แก้ปัญหาจอรถปรับต่ำสุดแล้วยังสว่างเกินไปตอนกลางคืน (ไม่ขอสิทธิ์ overlay ระบบ)
- **ประสิทธิภาพรถ & ค่าไฟฟ้า (`EfficiencyCalculator`):** ตั้งเรทค่าไฟหลายแบบ (บ้านปกติ / TOU Off-Peak / ตู้ DC / กำหนดเอง), ความจุแบตแก้ได้ (default `38.5 kWh`), คำนวณ `km/kWh`, `kWh/km`, `kWh/100km`, `Wh/km`, `บาท/กม.` + กราฟแนวโน้มทริป (`EfficiencyTrendView`)
- **สุขภาพแบต 12V / HV 112 เซลล์ & BCU (`BatteryCellMatrixView`):** แผนผัง `1P112S` LFP (`8 × 14`) แยกสี 🟢 เขียว / 🟡 เหลือง / 🔴 แดง แตะดูรายเซลล์ได้, รองรับวาง CSV และโหมด `[ตัวอย่าง]`, บันทึกค่า 12V/SOH/Delta mV/BCU ms + ปุ่มลัดเปิด **`Car Scanner ELM OBD2`**
- **ทางลัด Sport/Normal & Regen, โหมดขับขี่, ปักหมุดแอป, กลับหน้าเดิม**

## เอกสารเพิ่มเติม

- แผนพัฒนาทั้ง 3 เฟส: [docs/PLAN.md](docs/PLAN.md)
- คู่มือติดตั้งและทดสอบบนรถจริง: [docs/INSTALL_AND_TEST.md](docs/INSTALL_AND_TEST.md)

## โครงสร้างโปรเจกต์

```text
d:\DEV\NetaV\
├── scripts/
│   └── collect_headunit_diag.ps1   # สคริปต์เก็บข้อมูลจอ/overlay/GPS/package ผ่าน ADB (read-only)
├── docs/
│   ├── PLAN.md                     # แผนพัฒนา 3 เฟส
│   └── INSTALL_AND_TEST.md         # คู่มือติดตั้งและทดสอบบน Neta V
└── launcher/                       # Android Gradle Project (Kotlin + XML Views, minSdk 26, targetSdk 29)
```

## ดาวน์โหลด APK ล่าสุด (ลิงก์เดิมตลอด)

- **Latest APK:** `https://github.com/jetz001/NetaVluancher/releases/download/latest/app-debug.apk`
  *(อัปเดตอัตโนมัติผ่าน GitHub Actions ทุกครั้งที่ push โค้ดใน `launcher/`)*

## การ Build & ติดตั้ง

```powershell
# 1. สร้าง local.properties ชี้ไปที่ Android SDK ของคุณ
# sdk.dir=C\:\\Users\\<YOU>\\AppData\\Local\\Android\\Sdk

# 2. รัน unit tests และ build APK
cd launcher
gradle testDebugUnitTest assembleDebug

# 3. ติดตั้งลงจอ Neta V ผ่าน ADB (หรือคัดลอก app-debug.apk ลง USB Flash Drive)
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

## Roadmap

- **Phase 1 (Done):** Coexist Safe Launcher + Kestrel-65 EV Cockpit UI + Extra-Dim + GPS Test + EV Efficiency & Tariff + 112-Cell Battery Visual + Diagnostics Script
- **Phase 2 (Drafted & Built):** Compact Media Control Bar (`AudioManager.dispatchMediaKeyEvent`) + ELM327 Bluetooth (SPP, Read-Only guard) อ่าน `AT RV` (12V), BCU latency (`ms`), และ parser โครง UDS Mode 22 Custom PID
- **Phase 3 (Opt-in):** Accessibility Macro (Auto Fan/AC, Sport/Regen) และ optional `open-headunit` portrait adaptation
