# คู่มือติดตั้งและทดสอบ NetaV Launcher (`com.netav.safelauncher`)

## 1. เก็บข้อมูลจอ Neta V จริง (แนะนำก่อนติดตั้ง)
เปิด USB Debugging / Wireless ADB บนจอรถ แล้วรัน:
```powershell
cd d:\DEV\NetaV\scripts
.\collect_headunit_diag.ps1 -DeviceIp "<IP_ของจอรถ>:5555"
```
ไฟล์สำคัญที่ควรดู:
- `02_display_metrics.txt` — ขนาดจอ & DPI จริง
- `03_window_layers.txt` — ความสูงแถบแอร์ด้านล่าง & window z-order
- `04_location_gps.txt` — ยืนยันว่าจอ Android เปิด `GPS_PROVIDER` ให้แอปทั่วไปหรือไม่
- `10_interesting_packages.txt` — ชื่อ package ของตั้งค่ารถ, AA/CarPlay, และ Car Scanner

## 2. ติดตั้ง `.apk` บนรถ Neta V
- **ผ่าน ADB:**
  ```powershell
  adb install -r d:\DEV\NetaV\launcher\app\build\outputs\apk\debug\app-debug.apk
  ```
- **ผ่าน USB Flash Drive:** คัดลอก `app-debug.apk` ลง USB (FAT32/exFAT) เสียบจอรถ เปิด File Manager แล้วแตะติดตั้ง

## 3. สิ่งที่ควรเช็คหลังเปิดใช้งาน
1. **ขอบจอ:** แตะ **`ขอบจอ`** แล้วเลื่อน **ขอบล่าง** จนพ้นแถบแอร์ของรถพอดี (จำค่าไว้ถาวร)
2. **หรี่แสงพิเศษ (Extra-Dim):** แตะ **`หรี่แสง 0%`** แล้วปรับ `0–80%` ตอนกลางคืน (ทำงานเฉพาะในแอปนี้ ไม่ขอสิทธิ์ overlay ระบบ จึงไม่กระพริบ)
3. **ตัวเช็ค GPS จริง:** แตะที่ **เกจวงแหวนความเร็ว GPS** มุมขวาบนเพื่อดู Providers, จำนวนดาวเทียมจริง, ความแรง `dB-Hz`, และสรุปผล 3 สี:
   - 🟢 GPS ใช้งานได้จริง → ลง Google Maps/Waze + แชร์ Wi-Fi จากมือถือได้เลย
   - 🟡 มีชิป GPS แต่ยังไม่จับสัญญาณ → ลองจอดที่โล่ง
   - 🔴 ไม่มี GPS ตรง → ใช้ปุ่ม **Android Auto** (`open-headunit` / `HUR`) ดึง GPS จากมือถือแทน
4. **สุขภาพแบต 12V / HV 112 เซลล์ & BCU:** กดเปิดแถบ **`สุขภาพแบต`** เพื่อดู Cell Matrix เขียว/เหลือง/แดง (โหมด `[ตัวอย่าง]` หรือวาง CSV จริง), บันทึกค่า 12V/SOH/Delta mV/BCU ms, หรือเปิด **`Car Scanner ELM OBD2`**
5. **ประสิทธิภาพรถ & ค่าไฟฟ้า:** กด **`ค่าไฟ / kWh`** เพื่อตั้งเรทค่าไฟ (บ้านปกติ / TOU Off-Peak / ตู้ DC / กำหนดเอง), ความจุแบต (default `38.5 kWh`), และบันทึกทริปดูกราฟ
6. **ดู Log / Crash:** กด **`ดู Log`** หากพบอาการผิดปกติ หรือดึง `adb logcat -d -b crash`
