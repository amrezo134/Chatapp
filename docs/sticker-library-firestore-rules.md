# قواعد Firestore لمكتبة الملصقات (للنسخ، متنشرتش)

التطبيق مش بيقرا ولا بيكتب المكتبة من Firestore خالص. كل حاجة بتعدي على الـ Worker (بيكتب بالـ service account).
فالمطلوب إن أي مستخدم يتمنع من الكتابة والقراءة المباشرة في المجموعات دي، عشان محدش يزوّر ملصقات أو عدّادات.

## لو القواعد الحالية "ممنوع كل حاجة إلا المسموح"

مفيش حاجة تتضاف. المجموعات الجديدة ممنوعة تلقائيًا.

## للتأكيد (اختياري، بيتضاف جوه `match /databases/{database}/documents { ... }`)

```
    // مكتبة الملصقات: الـ Worker بس بيكتب ويقرا (بالـ service account)
    match /library_stickers/{id} {
      allow read, write: if false;
      match /reports/{uid} {
        allow read, write: if false;
      }
    }
    match /sticker_quota/{id} {
      allow read, write: if false;
    }
```

## تحذير مهم

لو القواعد الحالية فيها سطر عام زي `match /{document=**} { allow read, write: if request.auth != null; }`
فأي مستخدم هيقدر يكتب في المجموعات دي. في الحالة دي لازم السطر ده يتشال أو يتحدد، وأنا محتاج أشوف القواعد الحالية الأول.
(مفيش ملف قواعد في المشروع، ومقدرش أقراها من برّه.)

## الترتيب
1. ركّب النسخة الجديدة من التطبيق على كل التليفونات.
2. انشر القواعد دي من Firebase Console (Firestore Database > Rules > Publish).
