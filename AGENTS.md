# PersianSMS

## قواعد پروژه

- رابط را با Kotlin، Jetpack Compose و Material 3 پایدار بسازید. حداقل API پروژه ۲۴ است. برای ساخت از JDK 17 و Android SDK Platform 37.2 استفاده کنید.
- معماری هر قابلیت را در پوشهٔ خودش نگه دارید. رویدادها به ViewModel و وضعیت فقط‌خواندنی از StateFlow به رابط منتقل می‌شود. تنظیمات ساده در DataStore ذخیره می‌شوند. Room را هنگام نیاز به ذخیرهٔ پیامک اضافه کنید.
- رشته‌های رابط را در منابع اندروید نگه دارید و در همهٔ صفحه‌ها راست‌به‌چپ، دسترس‌پذیری و افزایش اندازهٔ قلم را رعایت کنید. برای متن پیام از جهت متن مبتنی بر محتوا با پیش‌فرض راست‌به‌چپ و برای شماره‌ها و کدها از جهت چپ‌به‌راست استفاده کنید.
- نام نمایشی در `config/branding.properties` تعریف می‌شود. برای نمایش نام از `R.string.app_name` استفاده کنید. شناسهٔ بسته مستقل از نام نمایشی است. آیکون راه‌انداز از `ic_launcher_foreground.xml`، `ic_launcher_background.xml` و منابع سازگار با API ۲۴ استفاده می‌کند.
- برنامه در زمان اجرا آفلاین است. مجوز اینترنت، تله‌متری، تبلیغات و سرویس ابری اضافه نکنید. محتوای پیامک و کدهای یک‌بارمصرف را در گزارش‌ها ثبت نکنید. پشتیبان‌گیری ابری و انتقال دادهٔ برنامه را غیرفعال نگه دارید.
- تا پیاده‌سازی و تأیید دریافت و ذخیرهٔ پایدار پیامک، نقش برنامهٔ پیش‌فرض پیامک را درخواست نکنید. پیام‌ها را خودکار حذف نکنید. در مراحل بعد، پیام‌های نامطمئن عادی نمایش داده شوند و اعلان معمولی دریافت کنند.
- نسخه‌های پایدار و سازگار را در `gradle/libs.versions.toml` نگه دارید و فایل‌های قفل را همراه تغییر وابستگی‌ها ثبت کنید. برای اندروید از Gradle و برای ابزارهای جاوااسکریپت از PNPM استفاده کنید.
- فرمان‌های گردش کار در `package.json` تعریف شده‌اند. انتشار محلی بدون امضا ساخته می‌شود. کلیدهای امضا و تنظیمات محلی را در Git ثبت نکنید.
- کامنت یا فرمان اضافه نکنید و لینت را فقط با درخواست صریح اجرا کنید.

## منابع رسمی

- [Android CLI](https://developer.android.com/cli) و [Android Agent Skills](https://github.com/android/skills)
- [Android Developers](https://developer.android.com/) و [معماری اندروید](https://developer.android.com/topic/architecture)
- [Kotlin](https://kotlinlang.org/docs/home.html)، [Kotlin Agent Skills](https://github.com/Kotlin/kotlin-agent-skills)، [Jetpack Compose](https://developer.android.com/compose) و [کارایی Compose](https://developer.android.com/develop/ui/compose/performance)
- [Material Design 3](https://m3.material.io/) و [نسخه‌های AndroidX](https://developer.android.com/jetpack/androidx/versions)
- [Gradle](https://docs.gradle.org/) و [Android Gradle Plugin](https://developer.android.com/build/releases/gradle-plugin)
- [Telephony](https://developer.android.com/reference/android/provider/Telephony)، [RoleManager](https://developer.android.com/reference/android/app/role/RoleManager) و [Room](https://developer.android.com/training/data-storage/room)
- [DataStore](https://developer.android.com/topic/libraries/architecture/datastore)
- [PNPM](https://pnpm.io/)، [Biome](https://biomejs.dev/)، [Ktlint](https://github.com/pinterest/ktlint) و [Android Lint](https://developer.android.com/studio/write/lint)
- [Vazirmatn](https://github.com/rastikerdar/vazirmatn) با مجوز [SIL OFL 1.1](app/src/main/res/raw/vazirmatn_ofl.txt)
