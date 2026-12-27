<div dir="rtl" align="center">

<img src="./public/favicon.svg" alt="لوگوی Subooli" width="64" height="64" />

# Subooli (سوبولی)

**استودیوی هوشمند زیرنویس کلمه‌به‌کلمه و متحرک ویدیو برای وب (Cloudflare Workers) و نسخه بومی اندروید (Kotlin)**

[English](./README.md) | فارسی

</div>

---

<div dir="rtl">

**Subooli** یک مخزن یکپارچه سریع و حریم‌خصوصی‌محور شامل **استودیوی وب روی Cloudflare Workers** در ریشه مخزن (`./`) و **اپلیکیشن بومی اندروید با کاتلین** (`Android/`) است که برای تولید، طراحی، ویرایش و چسباندن زیرنویس‌های متحرک کلمه‌به‌کلمه روی ویدیوهای عمودی (`9:16`) و افقی (`16:9`) ساخته شده است. این ابزار با تکیه بر مدل‌های Gemini در Google AI Studio، تایپوگرافی دقیق فارسی (راست‌به‌چپ) و انگلیسی/چندزبانه (چپ‌به‌راست)، پریست‌های سبک ریلز و تیک‌تاک، مدیریت چندکلیدی هوشمند و خروجی سخت‌افزاری MP4 را روی هر دو پلتفرم ارائه می‌دهد.

## ساختار کلی مخزن

| پوشه | پلتفرم | ویژگی‌های شاخص |
| --- | --- | --- |
| `./` (`src/`، `worker/`) | اپلیکیشن وب و Cloudflare Workers | React 19، TypeScript، Vite 6، Tailwind CSS v4، خروجی MP4 با `mediabunny` و WebCodecs، پراکسی بدون حافظه Cloudflare Worker |
| [`Android/`](./Android) | نسخه بومی اندروید (`com.subooli.app`) | Kotlin 2.1، Jetpack Compose و Material 3، Media3 `ExoPlayer` و `Transformer`، رمزنگاری `AndroidKeyStore` AES-GCM، ذخیره در گالری و اشتراک‌گذاری بومی |

---

## امکانات مشترک هر دو پلتفرم

### استخر چندکلیدی Gemini API و تلاش مجدد خودکار
- **حفظ کامل حریم خصوصی کلیدها**: هیچ کلیدی روی سرور ذخیره یا لاگ نمی‌شود. در نسخه وب، کلیدها فقط در `localStorage` مرورگر نگهداری شده و در هر درخواست از طریق هدر `x-gemini-api-key` به پراکسی بدون حافظه Cloudflare Worker ارسال می‌شوند. در نسخه اندروید، کلیدها با `AndroidKeyStore` (`AES/GCM/NoPadding`) رمزنگاری شده و به انتخاب شما **مستقیم** به Google AI Studio (`generativelanguage.googleapis.com`) یا از طریق **آدرس Cloudflare Worker اختصاصی** شما ارسال می‌گردند.
- **مسیریابی Sequential Fallback و Round-Robin**: افزودن تکی یا واردسازی گروهی کلیدها (در قالب `Label: AIza...`، `Label | AIza...` یا یک کلید در هر خط)، تست سلامت تکی و گروهی با نمایش زمان پاسخ (Latency)، دوره انتظار خودکار برای خطای `429` و کنار گذاشتن کلیدهای نامعتبر (`401`/`403`).
- **تلاش مجدد خودکار ۳ مرحله‌ای با تاخیر نمایی**: خطاهای موقت (`429`، `500`، `502`، `503`، `504`، `408` و قطعی شبکه) تا ۳ دور (`2s -> 4s -> 8s`) همراه با شمارش معکوس زنده و دکمه لغو (Cancel) به‌طور خودکار دوباره تلاش می‌شوند.

### تولید، ترجمه کلمه‌به‌کلمه و ادامه از نقطه توقف (Checkpoint)
- **انتخاب آزاد مدل‌های Gemini**: مدل پیش‌فرض `gemini-4-helium` است و از دریافت زنده فهرست مدل‌ها (**Fetch Models**) و ورود دستی شناسه مدل دلخواه پشتیبانی می‌کند.
- **رونویسی دقیق و ترجمه با انتخاب لحن**: تولید زیرنویس دقیق به زبان اصلی ویدیو یا ترجمه کلمه‌به‌کلمه به زبان مقصد با انتخاب لحن **محاوره‌ای (Colloquial)** یا **رسمی (Formal)**.
- **قطعه‌بندی ۶۰ ثانیه‌ای و ذخیره نقطه ادامه**: صدا به صورت محلی به قطعات ۶۰ ثانیه‌ای WAV مونو با نرخ ۱۶ کیلوهرتز تبدیل می‌شود. هر قطعه پس از تکمیل بلافاصله نمایش داده شده و ذخیره می‌گردد تا در صورت خطا، لغو یا رفرش صفحه، بتوانید دقیقاً از قطعه بعدی ادامه دهید.
- **کش هوشمند بر اساس اثرانگشت محتوا**: زیرنویس‌ها و نقاط ادامه بر اساس اثرانگشت محتوایی ویدیو ذخیره می‌شوند (حتی اگر نام فایل تغییر کند دوباره متصل می‌شوند) و تمامی ویرایش‌های دستی به‌صورت زنده ذخیره می‌مانند.

### تجربه کاربری کامل استودیو
- **۵ پریست انیمیشن آماده ریلز و تیک‌تاک**: `Pop Pill` (کپسول پاپ)، `Hormozi Bold` (بولد هورموزی)، `Karaoke Sweep` (کارائوکه با پر شدن تدریجی راست‌به‌چپ برای فارسی و چپ‌به‌راست برای لاتین)، `Neon Glow` (درخشش نئون) و `Minimal Clean` (مینیمال خوانا).
- **ویرایشگر کلمه‌به‌کلمه و تاریخچه ۵۰ مرحله‌ای Undo/Redo**: کلیک یا لمس هر کلمه برای پرش زمان ویدیو، ویرایش متن، تنظیم دقیق زمان شروع و پایان (`±0.05s`)، افزودن/حذف کلمه، جداسازی یا ادغام خطوط، بازچینش خطوط و جستجو و جایگزینی (در نسخه وب میانبرهای `Ctrl+Z` و `Ctrl+Shift+Z` حتی با صفحه‌کلید فارسی عمل می‌کنند).
- **طراحی دقیق و فونت‌های سفارشی**:
  - انتخابگر رنگ دو‌بعدی HSV (با ورودی‌های `RGB / HEX / HSL` و رنگ‌های آماده) روی دسکتاپ و موبایل.
  - کش محلی فونت‌های دلخواه (`.ttf/.otf/.woff/.woff2` در IndexedDB برای وب و `.ttf/.otf` در `filesDir/fonts/` برای اندروید) با پیش‌نمایش زنده فارسی و انگلیسی.
  - جابه‌جایی زیرنویس فقط هنگام کشیدن مستقیم خود کادر متن، همراه با خطوط تراز مرکز و راهنمای ناحیه امن ریلز و تیک‌تاک.
  - نسبت‌های `9:16` و `16:9` (`Cover`، `Fit`، `Blur`)، پنل تنظیمات قابل جمع‌شدن با دستگیره کشیدنی در موبایل، حالت تمام‌صفحه سینمایی با مخفی شدن خودکار کنترل‌های پخش پس از ۳ ثانیه، رابط دوزبانه **فارسی (پیش‌فرض راست‌به‌چپ)** و **انگلیسی (چپ‌به‌راست)** و تم **تیره / روشن**.

---

## نسخه وب و Cloudflare Workers (ریشه مخزن)

### ویژگی‌های اختصاصی وب
- **پراکسی بدون حافظه Cloudflare Worker (`worker/index.ts`)**: ارائه مسیرهای `/api/health`، `/api/models`، `/api/test-key` و `/api/transcribe` در کنار میزبانی فایل‌های استاتیک SPA از طریق `ASSETS`.
- **پخش روان سخت‌افزاری (GPU)**: پخش ویدیو با تگ بومی `<video>` در زیر یک لایه شفاف Canvas 2D برای زیرنویس با بررسی هوشمند تغییرات.
- **خروجی سمت کلاینت MP4، SRT و VTT**: خط لوله ترتیبی مبتنی بر `mediabunny` و WebCodecs بدون Seek فریم‌به‌فریم با زنجیره جایگزینی خودکار (`H.264 GPU -> WebCodecs CPU -> MediaRecorder`)، کپی بدون افت صدای اصلی، حفظ نرخ فریم دقیق ویدیو، رزولوشن تا 4K (`Original`، `1080p`، `720p`)، پروفایل‌های کیفیت (`Match Original`، `High`، `Compact`)، نمایش مشخصات ویدیوی اصلی و وضعیت موتور خروجی، به همراه دانلود فوری فایل‌های `.srt` و `.vtt`.

### فناوری‌ها (نسخه وب)
- **فرانت‌اند**: React 19، TypeScript، Vite 6، Tailwind CSS v4، Lucide Icons
- **رسانه**: `mediabunny`، WebCodecs API، `mp4-muxer`، Canvas 2D، Web Audio API
- **بک‌اند لبه و تست**: Cloudflare Workers (`@cloudflare/vite-plugin`، Wrangler 4)، Vitest 3

### ساختار نسخه وب

</div>

```text
Subooli/
├── worker/
│   └── index.ts                      # پراکسی بدون حافظه Cloudflare Worker و مسیردهی SPA
├── public/
│   └── favicon.svg                   # آیکون برند Subooli
├── src/
│   ├── main.tsx                      # نقطه ورود React 19
│   ├── App.tsx                       # مدیریت وضعیت استودیو، Undo/Redo، کش و چیدمان واکنش‌گرا
│   ├── index.css                     # Tailwind v4، متغیرهای تم تیره/روشن و انیمیشن‌ها
│   ├── types/subtitle.ts             # تایپ‌ها و اینترفیس‌های مشترک TypeScript
│   ├── services/                     # apiKeyPool، audioExtractor، geminiService، subtitleCache، fontStore
│   ├── engine/                       # presets، subtitleRenderer، videoExporter، subtitleExporter
│   ├── components/                   # Header، BrandLogo، VideoStage، تب‌ها، ColorPicker و مودال‌ها
│   ├── i18n/                         # translations.ts (فارسی/انگلیسی) و LanguageContext.tsx
│   └── __tests__/                    # تست‌های واحد Vitest (Worker، استخر کلید، Gemini، کش، خروجی)
├── Android/                          # نسخه بومی اندروید با کاتلین (بخش بعدی را ببینید)
├── vite.config.ts
├── vitest.config.ts
└── wrangler.jsonc
```

<div dir="rtl">

### اجرای محلی و استقرار روی Cloudflare Workers

دستورات زیر را مستقیماً از ریشه مخزن اجرا کنید:

</div>

```bash
# نصب وابستگی‌ها
npm install

# اجرای سرور توسعه محلی (Vite به همراه پراکسی Cloudflare Worker)
npm run dev

# بررسی تایپ‌ها و اجرای تست‌های واحد Vitest
npm run typecheck
npm test

# ساخت نسخه نهایی (SPA کلاینت + باندل Cloudflare Worker)
npm run build

# ورود به حساب Cloudflare و استقرار (بدون نیاز به تعریف Secret روی سرور)
npx wrangler login
npm run deploy
```

<div dir="rtl">

---

## نسخه بومی اندروید (`Android/`)

### ویژگی‌های اختصاصی اندروید
- **پخش سخت‌افزاری ۶۰ فریم (`Media3 ExoPlayer`)**: پخش بومی روان همراه با لایه شفاف Compose `Canvas` و موتور متن بومی HarfBuzz اندروید برای نمایش دقیق اتصالات فارسی و فونت‌های سفارشی.
- **خروجی سخت‌افزاری MP4 (`Media3 Transformer`)**: استفاده مشترک از `SubtitleCanvasRenderer` در لایه `BitmapOverlay` برای خروجی هم‌شکل با پیش‌نمایش، کپی مستقیم و بدون افت صدای اصلی، پشتیبانی از رزولوشن تا 4K (`اصلی`، `1080p`، `720p`) و پروفایل‌های کیفیت (`مطابق اصلی`، `کیفیت بالا`، `کم‌حجم`)، ذخیره مستقیم در گالری (`Movies/Subooli` با `MediaStore` و پشتیبان `FileProvider` در اندروید ۸ و ۹)، اشتراک‌گذاری بومی (Instagram Reels، TikTok، Telegram) و ذخیره `.srt` / `.vtt` با `CreateDocument`.
- **استخراج بومی صدا بدون FFmpeg**: تبدیل صدای ویدیو به قطعات ۶۰ ثانیه‌ای WAV مونو با نرخ ۱۶ کیلوهرتز از طریق `MediaExtractor` و `MediaCodec`.
- **اتصال ترکیبی API**: اتصال پیش‌فرض **مستقیم** به Google AI Studio با قابلیت تغییر به **آدرس Cloudflare Worker** اختصاصی شما از بخش تنظیمات API.

### فناوری‌ها و پیش‌نیازها (`Android/`)
- **زبان و رابط کاربری**: Kotlin `2.1.10`، Jetpack Compose (BOM `2025.02.00`)، Material 3
- **رسانه و شبکه**: Jetpack Media3 `1.5.1` (`ExoPlayer`، `Transformer`، `Effect`، `UI`)، OkHttp `4.12.0`، Kotlinx Serialization `1.8.0`، Coroutines `1.10.1`
- **پیش‌نیازهای ساخت**: AGP `8.8.2`، Gradle `8.11.1`، حداقل نسخه `minSdk = 26` (اندروید ۸ به بالا)، `compileSdk = 35`، `targetSdk = 35`، **JDK 17 یا JDK 21** (گریدل `8.11.1` از JDK 25 پشتیبانی نمی‌کند) و Android SDK Platform 35.

### ساختار پوشه `Android/`

</div>

```text
Android/app/src/main/java/com/subooli/app/
├── MainActivity.kt                  # میزبان تمام‌صفحه، مدیریت نوارهای سیستم و دکمه بازگشت
├── model/SubtitleModels.kt          # مدل‌های داده‌ای زیرنویس، استایل، کلیدها، چک‌پوینت و کش
├── data/                            # SecureKeyStorage، ApiKeyPoolManager، GeminiApiClient، SubtitleCacheRepository، CustomFontStore
├── engine/                          # SubtitlePresets، SubtitleCanvasRenderer، NativeAudioExtractor، Media3VideoExporter، SubtitleFileExporter، ColorMath
├── viewmodel/SubooliViewModel.kt    # وضعیت یکپارچه StateFlow، Undo/Redo ۵۰ مرحله‌ای و هماهنگی خروجی
├── ui/
│   ├── theme/SubooliTheme.kt        # پالت تیره/روشن و جهت چیدمان راست‌به‌چپ/چپ‌به‌راست
│   ├── StudioScreen.kt              # چیدمان واکنش‌گرا برای موبایل عمودی و تبلت/افقی
│   └── components/                  # Header، BrandLogo، VideoStage، تب‌ها، ColorPickerDialog و شیت‌ها
└── i18n/Strings.kt                  # متن‌های کامل فارسی (FA) و انگلیسی (EN)
```

<div dir="rtl">

### راهنمای ساخت و تست (`Android/`)

**در Android Studio**: پوشه `Android/` را در Android Studio (نسخه Ladybug یا جدیدتر) باز کنید، Gradle JDK را روی **JDK 17 یا JDK 21** تنظیم کرده، پروژه را Sync کنید و ماژول `app` را اجرا نمایید.

**در خط فرمان (Windows PowerShell)**:

</div>

```powershell
cd Android
$env:JAVA_HOME = "C:\Users\<you>\.jdks\jbr-21.0.11" # باید JDK 17 یا 21 باشد

# اجرای تست‌های واحد JVM
.\gradlew.bat testDebugUnitTest

# ساخت فایل APK نسخه دیباگ
.\gradlew.bat assembleDebug
```

<div dir="rtl">

**در خط فرمان (macOS / Linux)**:

</div>

```bash
cd Android
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

<div dir="rtl">

فایل APK خروجی در مسیر زیر ساخته می‌شود:

</div>

```text
Android/app/build/outputs/apk/debug/app-debug.apk
```
