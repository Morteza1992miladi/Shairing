<div align="center">

# ⚡ SimpleShare

**انتقال فوق‌سریع و بدون دردسر فایل، فیلم، ویدیو، عکس و اسناد بین دو گوشی اندرویدی**

*High-Speed Peer-to-Peer Android File Transfer via Wi-Fi Direct & Local Network*

[![Android CI](../../actions/workflows/android.yml/badge.svg)](../../actions/workflows/android.yml)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![Min SDK](https://img.shields.io/badge/Min%20SDK-24%20(Android%207.0)-3DDC84?logo=android&logoColor=white)

</div>

---

## ✨ ویژگی‌های کلیدی (Features)

- **انتقال مستقیم با وای‌فای دایرکت (Wi-Fi Direct):** انتقال فایل بین دو گوشی بدون نیاز به اینترنت، روتر یا سیم‌کارت.
- **پشتیبانی از شبکه محلی و هات‌اسپات (LAN / NSD):** کشف خودکار دستگاه‌ها روی وای‌فای مشترک یا هات‌اسپات و امکان اتصال مستقیم با آدرس IP.
- **سرعت بالا با بافر جریانی (256 KB / 1 MB TCP Window):** بهینه‌شده برای انتقال فیلم‌ها و ویدیوهای حجیم بدون افت سرعت.
- **رادار اتصال انیمیشنی:** نمایش لحظه‌ای دستگاه‌های نزدیک، سرعت انتقال (`MB/s`)، درصد پیشرفت و زمان باقی‌مانده (`ETA`).
- **سرویس پس‌زمینه پایدار (Foreground Service):** ادامه انتقال فایل‌های حجیم حتی در زمان خاموش شدن صفحه با اعلان زنده و دکمه لغو.
- **حریم خصوصی کامل بدون دسترسی‌های اضافه:** استفاده از **Android Photo Picker** و **Storage Access Framework** (بدون نیاز به دسترسی `READ_EXTERNAL_STORAGE` یا `MANAGE_EXTERNAL_STORAGE`).
- **ذخیره‌سازی هوشمند:** ذخیره خودکار عکس‌ها در `Pictures/SimpleShare`، فیلم‌ها در `Movies/SimpleShare`، فایل‌های صوتی در `Music/SimpleShare` و سایر فایل‌ها در `Download/SimpleShare`.
- **رابط کاربری فارسی و راست‌به‌چپ (RTL):** طراحی مدرن Material 3 با تم تیره و روشن، فونت **وزیرمتن (Vazirmatn)** و پشتیبانی از تبلت و گوشی.

---

## 🛠️ معماری و فناوری‌ها (Tech Stack)

- **زبان و UI:** Kotlin, Jetpack Compose, Material Design 3, Navigation Compose (`@Serializable` type-safe routes)
- **شبکه و انتقال داده:** Android `WifiP2pManager`, `NsdManager`, Full-Duplex TCP Sockets (`TransferProtocol`)
- **ذخیره‌سازی و تنظیمات:** Jetpack `DataStore Preferences`, `MediaStore`, `FileProvider`
- **تصاویر و تایپوگرافی:** Coil (`coil-compose`), Vazirmatn & Space Grotesk

---

## 📱 نحوه استفاده (How to Use)

1. برنامه **SimpleShare** را روی هر دو گوشی اندرویدی نصب و باز کنید.
2. در گوشی گیرنده، گزینه **«دریافت فایل»** را بزنید تا رادار دریافت و شبکه محلی فعال شود.
3. در گوشی فرستنده، فایل‌ها، فیلم‌ها یا عکس‌های مورد نظر را انتخاب کرده و **«جستجوی گوشی مقابل و ارسال»** را بزنید.
4. روی نام گوشی گیرنده (یا از طریق **اتصال دستی با IP**) کلیک کنید تا انتقال فوراً با حداکثر سرعت آغاز شود.

---

## 🔧 ساخت پروژه و دریافت APK (Build & CI)

### ساخت خودکار در GitHub Actions
پس از انتشار پروژه در GitHub، در تب **Actions** فایل نصب اندروید (`SimpleShare-debug-apk`) به صورت خودکار ساخته شده و در بخش **Artifacts** قابل دانلود است.

### ساخت محلی (Local Build)
```bash
# 1. Decode the debug signing keystore (first time only)
base64 -d debug.keystore.base64 > debug.keystore

# 2. Run unit tests & build APK
./gradlew testDebugUnitTest assembleDebug
```
فایل APK خروجی در مسیر زیر ساخته می‌شود:
`app/build/outputs/apk/debug/app-debug.apk`

---

## 📄 مجوز (License)

این پروژه تحت مجوز [MIT License](LICENSE) منتشر شده است.
