# NEXUS — گزارش تحویل فاز ۱

**وضعیت: کامل نیست.** کار انجام شده ولی بیلد Android هنوز اجرا نشده است.

## تأییدشده (اجرا شد)
- ۱۰۶ تست `core` قبل و بعد از تغییرات پاس شد (با kotlinc 2.0.21 و JUnit 4، نه از طریق Gradle).
- منطق checksum با Gradle 8.9 تست شد: AAR مفقود، بدون پین، پین درست، غلط و بدشکل.
- اسکریپت applyzip: یک حالت معتبر و شش ورودی مخرب.
- YAML و نحو bash ورک‌فلوها، و wrapper تگ‌های gomobile.
- Gradle Wrapper 8.9 با SHA-256 توزیع تولید شد.

## تأییدنشده (باید در CI بررسی شود)
- `./gradlew` روی پروژه، resolve وابستگی‌ها، APK دیباگ و ریلیز، R8، lint.
- `verifySqlDelightMigration` با `1.db` (این فایل دستی از `Nexus.sq` ساخته شد).
- هیچ‌کدام از ورک‌فلوها روی GitHub اجرا نشده‌اند.
- checksum واقعی `libbox.aar` هنوز پین نشده است.

## تغییرات
- Wrapper، `.gitignore`، `.gitattributes`
- `gradle/verify-libbox.gradle.kts`، `app/libbox.sha256`
- `app/build.gradle.kts` (lint، zxing در version catalog)، `data/build.gradle.kts` (بررسی migration)
- ProGuard: نگه‌داشتن شماره خط
- ورک‌فلوها: `android.yml`، `release.yml` (جدید)، `libbox.yml`، `applyzip.yml`
- `scripts/gomobile-tags.sh` و مستندات
- حذف ۱۴ فایل قدیمی ریشه و ۶ ورک‌فلو (`build`، `libbox2` تا `libbox6`)
- applyzip دیگر بیلد و انتشار نمی‌کند؛ انتشار APK دیباگ گزینه‌ی دستی Android CI است.
- Application ID، امضا، `versionCode` و جدول‌های دیتابیس تغییر نکرده‌اند.

## ریسک‌ها و کارهای باقی‌مانده
- فاز ۰ (`NEXUS_MASTER_AUDIT.md`) در مخزن وجود ندارد؛ ممیزی کامل انجام نشده است.
- Kotlin 2.0.21 رسماً تا Gradle 8.8 پشتیبانی کامل دارد؛ AGP 8.7.3 حداقل 8.9 می‌خواهد. احتمال هشدار deprecation هست.
- Gradle dependency verification/locking اضافه نشده است (به دسترسی Maven نیاز دارد).
- lint فعلاً گزارش می‌دهد و بیلد را متوقف نمی‌کند.
- تحلیل ایستای جداگانه (مثل detekt) اضافه نشده است.

## شرط پذیرش پیش از فاز ۲
Android CI سبز شود، و پین libbox ثبت شود.
