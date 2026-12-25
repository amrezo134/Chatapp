# النشر والتحميل (بعد ما الريبو بقى خاص)

قاعدة عمرو (١٧ ديسمبر ٢٠٢٦):

1. كل نسخة جديدة من التطبيق بتتنشر كـ Release على الريبو **الخاص** (`amrezo134/Chatapp`)، فكل النسخ بتفضل موجودة هناك بالترتيب.
2. الريبو **العام** (`amrezo134/chatapp-downloads`) فيه release واحد ثابت اسمه `latest`، وجواه آخر نسخة من كل منتج بس:
   - `Chatapp.apk` + `latest.json` (تطبيق الأندرويد)
   - `Chatapp-Desktop-Setup.exe` + `Chatapp-Desktop-Portable.zip` + `desktop.json` (تطبيق ويندوز)
   أول ما تنزل نسخة جديدة، الملف القديم بيتشال وبيتحط الجديد مكانه.
3. ممنوع يدخل الريبو العام كود ولا keystore ولا أي سر. ملفات التطبيق والمانيفستات وبس.

## بعد كل نسخة جديدة

```bash
GH_TOKEN=... ./scripts/publish-downloads.sh android      # أبك التطبيق + latest.json
GH_TOKEN=... ./scripts/publish-downloads.sh desktop      # نسخة ويندوز (Setup + Portable)
GH_TOKEN=... ./scripts/publish-downloads.sh mail-android # أبك Creatix Mail (ريبو creatix-mail-downloads)
GH_TOKEN=... ./scripts/publish-downloads.sh mail-desktop # نسخة ويندوز لـ Creatix Mail
```

السكربت بياخد أحدث release مطابق من الريبو الخاص (أو الـ tag اللي بتحدده)، بينزّل ملفاته، بيسمّيها بالاسم الثابت في الريبو العام، بيشيل الملف القديم اللي بنفس الاسم، بيرفع الجديد، وبيحدّث وصف الـ release بالأرقام الحالية.

## ليه الشكل ده

- لينك واحد ثابت بيتشارك: https://github.com/amrezo134/chatapp-downloads/releases/latest
- لينك الأبك نفسه ثابت كمان: `https://github.com/amrezo134/chatapp-downloads/releases/download/latest/Chatapp.apk`
- تحديث التطبيق من جوه التطبيق بيسأل الـ Worker على `/app/latest`، والـ Worker بيقرا `latest.json` من الـ tag `latest` في الريبو العام.
- تطبيقات ويندوز بتسأل `/desktop/latest` و `/mail-desktop/latest`، والـ Worker بيقرا `desktop.json` و `mail-desktop.json` من الريبو العام. لو المانيفست مش موجود بيرجع للريبو الخاص بتوكن محفوظ في سيرفر الـ Worker بس (`GITHUB_TOKEN`).

## الريبو العام للتطبيق التاني

Creatix Mail ليه ريبو تحميل عام منفصل: `amrezo134/creatix-mail-downloads` (نفس الشكل: release اسمه `latest` فيه `CreatixMail.apk` و `latest.json` و `CreatixMail-Desktop-Setup.exe` و `CreatixMail-Desktop-Portable.zip` و `mail-desktop.json`).

لاحظ: التطبيقات بتقرا المانيفست من `releases/download/latest/<manifest>` — مش من `/releases/latest` — عشان لينك الـ tag ثابت ومبيتأثرش بترتيب النشر.

## مواقع الويب

| الموقع | العنوان | بيتنشر إزاي |
| --- | --- | --- |
| موقع Chatapp | https://creatix-chat.pages.dev | أي push على branch `gh-pages` في ريبو Chatapp بينشر أوتوماتيك |
| موقع Creatix Mail | https://creatix-mail.pages.dev | من Actions في ريبو Chatapp: شغّل "Deploy mail web app to Cloudflare Pages" |

موقع Mail مصدره branch `gh-pages` في ريبو Creatix-Mail، بس الـ workflow موجود في ريبو Chatapp لأن هو اللي فيه مفاتيح Cloudflare. بعد أي تعديل في موقع الميل، شغّل الـ workflow ده (Run workflow).
