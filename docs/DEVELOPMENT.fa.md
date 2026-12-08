<div dir="rtl" lang="fa">

# توسعه پالین

[English](DEVELOPMENT.md) · [فهرست فارسی](README.fa.md)

1. Android SDK Platform 37.2 و ابزارهای جاری `platform-tools` را نصب کن. مسیر SDK را با `ANDROID_HOME` یا فایل محلی و خارج از گیت `local.properties` مشخص کن.
2. برای کامپایل برنامه از JDK 17 استفاده کن. نسخه جداگانه JVM فرایند Gradle در `gradle/gradle-daemon-jvm.properties` تعیین شده؛ JDK 25 سازگار را تنظیم کن یا اجازه بده Gradle نسخه تعیین‌شده را بگیرد.
3. Node.js سازگار با نسخه pnpm در `package.json` را نصب و pnpm را به `PATH` اضافه کن. فرمان‌های `dev`، `install` و `screenshot` به Android CLI و فرمان `logs` به `adb` نیاز دارند.
4. وابستگی‌های ابزارهای جاوااسکریپت را با `pnpm install --frozen-lockfile` نصب کن. Gradle وابستگی‌ها را طبق فهرست نسخه‌ها و فایل‌های قفل‌شده از Google Maven، Maven Central و Gradle Plugin Portal می‌گیرد.

| فرمان | نتیجه |
| --- | --- |
| `pnpm dev` | ساخت، نصب و اجرای نسخه دیباگ؛ در صورت چند دستگاه با `ANDROID_SERIAL` دستگاه را مشخص کن |
| `pnpm build` | ساخت APK دیباگ |
| `pnpm install` | نصب وابستگی‌های جاوااسکریپت با مدیر بسته |
| `pnpm run install` | ساخت و نصب APK دیباگ |
| `pnpm release` | ساخت APK کوچک‌شده و بدون امضای Release |
| `pnpm release:signed [--universal]` | ساخت و بررسی APK رسمی با واردکردن رمز در ترمینال |
| `pnpm release:unsigned [--universal]` | ساخت و بررسی خروجی بدون امضا در پوشه داده محلی |
| `pnpm release:verify [APK]` | بررسی APK امضاشده |
| `pnpm release:install [APK]` | بررسی و به‌روزرسانی برنامه روی دستگاه |
| `pnpm release:key` | نمایش مسیر و مشخصات عمومی کلید رسمی |
| `pnpm lint`، `pnpm check` | بررسی‌های توسعه در صورت درخواست صریح |

اسکریپت‌ها در یونیکس از `./gradlew` و در ویندوز از `gradlew.bat` استفاده می‌کنند. نام، نسخه و آیکن در `config/branding.properties` تعریف می‌شوند. `APP_VERSION_NAME` نسخه نمایشی، `APP_VERSION_CODE` کد نسخه اندروید و `APP_ICON` مسیر نسبی PNG مربعی با زمینه شفاف از ریشه پروژه است. تصویر روشن با جزئیات تیره، خوانایی نشان اعلان را حفظ می‌کند. Gradle همان تصویر را برای لانچر و نشان داخل برنامه بسته‌بندی می‌کند و نشان تک‌رنگ اعلان را از آن می‌سازد. شناسه نسخه اصلی `org.persiansms.app` است. نسخه دیباگ با شناسه `org.persiansms.app.debug` و نام‌های `DEBUG_APP_NAME_FA` و `DEBUG_APP_NAME_EN` در کنار نسخه اصلی با داده جدا نصب می‌شود.

## ساخت از یک کپی تمیز

```sh
sdkmanager "platforms;android-37.2" "build-tools;36.0.0"
./gradlew :app:assembleDebug
```

شرایط استفاده را در SDK Manager یا `sdkmanager --licenses` بررسی کن. فایل تولیدی `palin.pack` در گیت نیست و برای کامپایل لازم نیست. اگر نباشد، مسیر موجود پیام‌ها را هنگام نبود مدل در صندوق نگه می‌دارد. در بررسی‌های عمومی از نمونه ساختگی استفاده کن؛ [راهنمای ابزار مدل](../tools/antispam_ml/README.md) ورودی‌های محلی بررسی هم‌ارزی را توضیح می‌دهد.

## آزمون‌های بازگشت پیامک

```sh
./gradlew --parallel :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
adb -s SERIAL shell am instrument -w org.persiansms.app.debug.test/org.persiansms.app.sms.SmsRegressionInstrumentation
```

APK برنامه و آزمون را روی شبیه‌ساز انتخاب‌شده نصب کن؛ نتیجه مورد انتظار `INSTRUMENTATION_CODE: -1` است. برای یک مورد از `-e case CASE_NAME` استفاده کن. گزینه `-e syntheticTelephony true` فقط روی شبیه‌ساز اختصاصی با مخزن پیامک خالی و پس از دادن نقش پیش‌فرض و مجوزهاست. آزمون‌ها پیام‌های ساختگی را وارد و سپس پاک می‌کنند و برای ارسال از رابط شبیه‌سازی‌شده استفاده می‌کنند. برای فرمان میزبان و آزمون‌ها محدودیت زمانی در نظر بگیر.

## انتشار و امضا

بررسی انتشار مجوز جداگانه می‌خواهد: مانیفست ادغام‌شده، صلاحیت نقش پیش‌فرض، مهاجرت، ارسال و دریافت، بازیابی پس از خطا، اعلان، از دست رفتن مجوز و اسکرول را با ورودی ساختگی بررسی کن. پیش از توزیع، دریافت و ثبت پایدار پیامک را تایید کن. خروجی دیباگ در `app/build/outputs/apk/debug/PALIN-debug.apk` و خروجی تکی بدون امضا در `app/build/outputs/apk/release/PALIN-release-unsigned.apk` است. برای خروجی رسمی به [راهنمای انتشار](ANDROID_RELEASE.fa.md) برو.

[Android CLI](https://developer.android.com/cli) · [امضای اندروید](https://developer.android.com/studio/publish/app-signing) · [هش‌های Gradle Wrapper](https://gradle.org/release-checksums/)

</div>
