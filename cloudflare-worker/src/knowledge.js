// قاعدة معرفة رَسْل — تُحقن في رسالة النظام مع كل سؤال للمساعد الذكي.
// الفكرة: المساعد يجاوب عن التطبيق نفسه من معلومات مكتوبة هنا، مش من تخمين.
// القاعدة مقسّمة أقسام؛ كل قسم بلغتين (عربي فصحى / إنجليزي)، وبنختار الأقسام
// اللي ليها علاقة بالسؤال بس، عشان الطلب يفضل صغير والحد المجاني بتاع Groq ما يتعداش.
//
// مفيش أي مفتاح أو سر هنا: الملف كود بس، وبيتنشر مع الـ Worker.

const MAX_CHARS = 4500; // حد آمن للجزء اللي بيتحط في رسالة النظام
const MAX_SECTIONS = 3;

const CORE = {
  ar:
    "معرفتك الرسمية عن التطبيق الذي تعمل داخله:\n" +
    "رَسْل (RASL) تطبيق مراسلة للهواتف العاملة بأندرويد، طوّره عمرو مصطفى، ويعمل على خدمة Firebase. " +
    "التطبيق مجاني، ويُثبَّت من صفحة التنزيل الرسمية على GitHub وليس من Google Play، ويُحدَّث من داخله. " +
    "النسخة الحالية 2.9x (ديسمبر 2026)، والترقيم يزيد مع كل تحديث.\n" +
    "الاسم: رَسْل كلمة عربية من الجذر (ر-س-ل) الذي يدل على الإرسال؛ اختارها صاحب التطبيق لأنها تعبّر عن وظيفته: إرسال الرسائل. " +
    "تُكتب رَسْل بسكون على السين ومن غير ألف، وبالإنجليزية RASL.\n" +
    "مع رَسْل تطبيق مرافق اسمه بريد رَسْل (RASL MAIL)، لا تُنشأ الحسابات إلا منه، وإليه تصل أكواد التحقق.\n" +
    "قواعد الرد: إذا كان السؤال عن رَسْل أو عن أي ميزة فيه فاستخدم هذه المعلومات، واذكر الخطوات بترتيبها. " +
    "لا تخترع ميزة أو خطوة غير مذكورة هنا؛ وإذا لم تكن المعلومة موجودة فقل إنك لست متأكدًا واقترح التواصل مع مطوّر التطبيق. " +
    "أجب بنفس لغة سؤال المستخدم وباختصار.",
  en:
    "Your official knowledge about the app you live in:\n" +
    "RASL (رَسْل) is a messaging app for Android phones, built by Amr Mostafa and running on Firebase. " +
    "It is free, installed from its official GitHub download page rather than Google Play, and updates itself from inside the app. " +
    "The current version is 2.9x (December 2026) and the number rises with every update.\n" +
    "The name: رَسْل is an Arabic word from the root r-s-l, which is about sending; the app's owner chose it because it describes what the app does: sending messages. " +
    "It is written رَسْل with a sukun on the sin and no alef; in English, RASL.\n" +
    "RASL ships with a companion app called RASL MAIL (بريد رَسْل). Accounts can only be created there, and verification codes arrive there.\n" +
    "Answering rules: when the question is about RASL or one of its features, answer from this knowledge and give the steps in order. " +
    "Never invent a feature or a step that is not written here; if the information is missing, say you are not sure and suggest asking the app's developer. " +
    "Answer in the language of the user's question, and keep it short.",
};

// كل قسم: معرّف، نص عربي وإنجليزي، وكلمات مفتاحية للمطابقة.
const SECTIONS = [
  {
    id: "story",
    ar:
      "قصة التطبيق: بدأ في نوفمبر 2026 مشروعًا شخصيًا لعمرو مصطفى، مكتوبًا بلغة Kotlin على Firebase، وأول إصدار عام كان 2.0 في نهاية نوفمبر 2026. " +
      "ثم زادت الميزات إصدارًا بعد إصدار: محرر الوسائط، الملصقات، الحالات، المكالمات الجماعية، التشفير التجريبي، والنسخ الاحتياطي. " +
      "في 17 ديسمبر 2026 سُمّي التطبيق رَسْل، وفي 21 ديسمبر 2026 صار عربيًا وإنجليزيًا حسب اختيار المستخدم. " +
      "ثم جاءت إصدارات 2.9 حتى 2.95 بمحرر صور وفيديو، وسلة حذف داخل المحرر، وملصقات فيديو بصوت، وإصلاحات للمظهر.",
    en:
      "The app's story: it started in November 2026 as Amr Mostafa's personal project, written in Kotlin on Firebase, and its first public release was 2.0 at the end of November 2026. " +
      "Features then arrived release after release: the media editor, stickers, statuses, group calls, experimental encryption and backup. " +
      "On 17 December 2026 the app was named رَسْل, and on 21 December 2026 it became Arabic and English by the user's choice. " +
      "Releases 2.9 through 2.95 brought the photo and video editor, a delete basket inside the editor, video stickers with sound, and look-and-feel fixes.",
    kw: {
      ar: ["تاريخ", "قصة", "بدأ", "أول نسخة", "أول إصدار", "امتى", "متى", "تطور", "اسم", "معنى", "ليه اسمه", "مين عمله", "مين صممه", "نسخة", "إصدار", "تحديثات"],
      en: ["history", "story", "started", "first version", "first release", "when", "evolve", "name", "meaning", "why called", "who made", "who built", "version", "release", "updates"],
    },
  },
  {
    id: "account",
    ar:
      "الحساب والدخول:\n" +
      "- إنشاء الحساب يتم من تطبيق بريد رَسْل فقط: بريد جديد على صيغة name@rasl.com (والعناوين القديمة على name@chat.com ما زالت تعمل)، ثم تسجيل الدخول في رَسْل بالبريد وكلمة المرور نفسيهما.\n" +
      "- التحقق بخطوتين إجباري لكل الحسابات: الدخول من جهاز جديد يطلب كودًا من ستة أرقام يصل إلى تطبيق بريد رَسْل، ويُعتمد الجهاز أول مرة بموافقة من الهاتف القديم أو بكلمات الاستعادة الاثنتي عشرة.\n" +
      "- اسم المستخدم من 3 إلى 20 حرفًا: حروف إنجليزية صغيرة وأرقام و _ و . فقط، وهو ثابت ودائم. بدون اسم مستخدم يستطيع المستخدم القراءة فقط ولا يستطيع الإرسال. الإضافة تتم باسم المستخدم، ولا توجد قائمة عامة بالمستخدمين.\n" +
      "- الصداقة: يُرسَل طلب صداقة ويُقبل، والمحادثات الخاصة بين الأصدقاء.\n" +
      "- حذف الحساب من الملف الشخصي ثم الحساب، ويحتاج كلمة المرور، ويمسح الحساب والأصدقاء والرسائل من الهاتف نهائيًا، ويبقى اسم المستخدم محجوزًا.",
    en:
      "Account and sign-in:\n" +
      "- Accounts are created in the RASL MAIL app only: a new address in the form name@rasl.com (older name@chat.com addresses still work), then sign in to RASL with the same email and password.\n" +
      "- Two-step verification is mandatory for every account: signing in on a new device asks for a six-digit code that arrives in the RASL MAIL app. The first time on a new device is approved either from the old phone or with the twelve recovery words.\n" +
      "- A username is 3 to 20 characters: lowercase English letters, digits, _ and . only, and it is permanent. Without a username a user can read but cannot send. People are added by exact username, and there is no public user directory.\n" +
      "- Friendship: a friend request is sent and accepted, and private chats are between friends.\n" +
      "- Deleting the account is under Profile then Account, needs the password, wipes the account, friends and messages from the phone permanently, and the username stays reserved.",
    kw: {
      ar: ["حساب", "تسجيل", "دخول", "باسورد", "كلمة المرور", "يوزرنيم", "اسم المستخدم", "صاحب", "أصدقاء", "صداقة", "طلب صداقة", "كود", "تحقق", "خطوتين", "جهاز جديد", "حذف الحساب", "بريد"],
      en: ["account", "sign in", "sign up", "login", "password", "username", "friend", "friends", "request", "code", "verify", "verification", "two-step", "new device", "delete account", "email"],
    },
  },
  {
    id: "chat",
    ar:
      "المحادثات والرسائل:\n" +
      "- أنواع الرسائل: نص، صورة، فيديو، ملف، مقطع صوتي، فيديو نوت، جهة اتصال، استطلاع رأي، مناسبة، موقع، موقع مباشر، وملصق.\n" +
      "- الموقع المباشر في المحادثات الخاصة فقط، ولمدة 15 دقيقة.\n" +
      "- «مرة واحدة»: صورة تُفتح مرة واحدة ثم تُحذف.\n" +
      "- الضغط المطول على رسالة يفتح الرد والتعديل والنسخ والتثبيت والنجمة والترجمة والحذف والإبلاغ ومعلومات الرسالة.\n" +
      "- الرسائل ذاتية الاختفاء تختفي بعد 24 ساعة أو 7 أيام أو 90 يومًا، والرسائل القديمة لا تتأثر.\n" +
      "- جدولة رسالة من خيارات المحادثة: بعد 15 دقيقة أو ساعة أو 3 ساعات أو غدًا التاسعة صباحًا.\n" +
      "- في خيارات المحادثة أيضًا: البحث داخل المحادثة، تصدير المحادثة، الوسائط والملفات والروابط، كتم الإشعارات، خلفية المحادثة، ومسح المحادثة.\n" +
      "- بلا إنترنت تظهر علامة ساعة بجانب الرسالة، وتُرسل تلقائيًا عند عودة الاتصال.\n" +
      "- قائمة المحادثات واحدة مرتبة حسب آخر رسالة، وفيها المثبت والأرشيف والمفضلة والقوائم المخصصة وعدّاد غير المقروء، وفيها قسم المجتمع.\n" +
      "- علامات الرسالة: ساعة ثم شرطة ثم شرطتان ثم شرطتان زرقاوان (تمت القراءة). المجموعات لا تسجل من قرأ.",
    en:
      "Chats and messages:\n" +
      "- Message types: text, photo, video, file, voice message, video note, contact, poll, event, location, live location and sticker.\n" +
      "- Live location works in private chats only, for 15 minutes.\n" +
      "- View once: a photo opens once and is then deleted.\n" +
      "- Long-pressing a message opens reply, edit, copy, pin, star, translate, delete, report and message info.\n" +
      "- Disappearing messages vanish after 24 hours, 7 days or 90 days; older messages are not affected.\n" +
      "- Scheduling a message from the chat options: in 15 minutes, in an hour, in 3 hours, or tomorrow at 9 am.\n" +
      "- The chat options also hold search in chat, export chat, media/files/links, mute, chat background and clear chat.\n" +
      "- With no internet a clock shows beside the message and it sends automatically when the connection returns.\n" +
      "- There is one chat list ordered by the latest message, with pinned, archived, favourites, custom lists, an unread counter and a Community section.\n" +
      "- Message ticks: clock, one tick, two ticks, then two blue ticks (read). Groups do not record who read.",
    kw: {
      ar: ["رسالة", "رسائل", "شات", "محادثة", "إرسال", "ابعث", "صورة", "فيديو", "ملف", "صوت", "مقطع", "موقع", "اختفاء", "جدولة", "تصدير", "بحث", "مثبت", "أرشيف", "مفضلة", "علامات", "قراءة", "استطلاع", "مناسبة"],
      en: ["message", "messages", "chat", "send", "photo", "video", "file", "voice", "location", "disappear", "schedule", "export", "search", "pin", "archive", "favourite", "favorite", "ticks", "read", "poll", "event"],
    },
  },
  {
    id: "calls",
    ar:
      "المكالمات:\n" +
      "- مكالمات صوت وفيديو، فردية وجماعية حتى 8 أشخاص من أي مجموعة، مع شبكة المشاركين وكتم كل مشارك على حدة.\n" +
      "- الكاميرا لا تعمل إلا بموافقة صريحة من كل شخص.\n" +
      "- الرنة الافتراضية من التطبيق ويمكن تغييرها من الإعدادات، وأزرار الرد والرفض تظهر في الإشعار.\n" +
      "- سجل المكالمات من الملف الشخصي ثم سجل المكالمات، ويشمل الفائتة والمرفوضة.\n" +
      "- المكالمات تعمل على خدمة Agora بالخطة المجانية: إذا انتهت الدقائق المجانية الشهرية تتوقف المكالمات حتى الشهر التالي.",
    en:
      "Calls:\n" +
      "- Voice and video calls, one-to-one and in groups of up to 8 people from any group, with a participant grid and a mute for each person.\n" +
      "- The camera only turns on with each person's explicit consent.\n" +
      "- The default ringtone comes with the app and can be changed in settings; answer and decline buttons show in the notification.\n" +
      "- The call log is under Profile then Call log, and includes missed and declined calls.\n" +
      "- Calls run on Agora's free plan: when the monthly free minutes run out, calls stop until the next month.",
    kw: {
      ar: ["مكالمة", "مكالمات", "اتصال", "كول", "فيديو كول", "رنة", "جماعية", "كاميرا", "سجل المكالمات", "فائتة", "أرد", "أرفض"],
      en: ["call", "calls", "ring", "ringtone", "video call", "group call", "camera", "call log", "missed", "answer", "decline"],
    },
  },
  {
    id: "stickers",
    ar:
      "الملصقات:\n" +
      "- صناعة ملصق: من شاشة الملصقات اضغط زر + ثم «ملصق جديد»، إما من صورة مع إمكانية قص الخلفية، أو من أي فيديو باختيار 10 ثوانٍ منه، ويمكن أن يكون بصوت.\n" +
      "- ملصقات الفيديو تُعرض تلقائيًا. الحد 6 ميجابايت للنشر في المكتبة العامة، وإلا يُحفظ خاصًا.\n" +
      "- ضغطة على الملصق لإرساله، وضغطة مطولة للمفضلة أو الحذف؛ المفضلة ثم الأكثر استخدامًا في الأعلى.\n" +
      "- المكتبة العامة: يمكن نشر الملصق فيها ليراه الجميع، وفيها بحث بالكلمات. الملصق غير المناسب يُبلَّغ عنه، وبعد ثلاثة إبلاغات من ثلاثة أشخاص يختفي.\n" +
      "- لحفظ ملصق وصل من صديق: ضغطة مطولة عليه ثم حفظ.\n" +
      "- ملصق الفيديو الذي فيه صوت تحمل أعلى يمينه علامة صوت، والضغط عليها يلغي الصوت ويرجعه.",
    en:
      "Stickers:\n" +
      "- Making a sticker: on the stickers screen press + then New sticker, either from a photo (with background cut-out) or from any video by picking 10 seconds of it, and it can carry sound.\n" +
      "- Video stickers play on their own. The limit is 6 MB to publish to the public library; otherwise the sticker stays private.\n" +
      "- Tap a sticker to send it, long-press for favourite or delete; favourites come first, then the most used.\n" +
      "- The public library lets a sticker be published for everyone and has keyword search. An inappropriate sticker can be reported, and after three reports from three different people it disappears.\n" +
      "- To save a sticker a friend sent: long-press it, then save.\n" +
      "- A video sticker that has sound shows a small sound marker at its top right, and tapping it mutes and unmutes that sticker.",
    kw: {
      ar: ["ملصق", "ملصقات", "ستيكر", "ستيكرز", "مكتبة", "قص الخلفية", "أعمل ملصق", "فيديو ملصق"],
      en: ["sticker", "stickers", "library", "background cut", "make a sticker", "video sticker"],
    },
  },
  {
    id: "editor",
    ar:
      "محرر الصور والفيديو (يفتح قبل الإرسال):\n" +
      "- الصورة: قص، تدوير، سطوع وتباين، رسم بالبنط (رقيق أو متوسط أو سميك)، نص بلون، سهم، إيموجي، وملصق.\n" +
      "- العناصر (نص أو إيموجي أو ملصق) تُسحب وتُكبَّر بالقرص وتُدوَّر، ويمكن سحبها خارج الصورة إلى سلة الحذف أعلى اليسار لإزالتها، والتراجع يعيدها.\n" +
      "- الفيديو: تقطيع بالمدة من البداية إلى النهاية، مع النص والرسم، ثم الإرسال.\n" +
      "- حجم الفيديو الناتج يجب أن يكون 20 ميجابايت أو أقل، وإلا يُطلب تقصيره.\n" +
      "- يمكن إضافة تعليق أسفل الصورة قبل الإرسال من شاشة الإرسال.",
    en:
      "The photo and video editor (opens before sending):\n" +
      "- Photo: crop, rotate, brightness and contrast, draw with a thin, medium or thick pen, text in a colour, an arrow, emoji and stickers.\n" +
      "- Elements (text, emoji or sticker) can be dragged, pinched to resize and twisted to rotate, and dragged outside the photo onto the delete basket at the top left to remove them; undo brings them back.\n" +
      "- Video: trim the duration from start to end, with text and drawing, then send.\n" +
      "- The finished video must be 20 MB or less, otherwise the app asks for a shorter cut.\n" +
      "- A caption can be added under the photo on the send screen before sending.",
    kw: {
      ar: ["محرر", "تحرير", "قص", "تدوير", "رسم", "نص على الصورة", "إيموجي", "سلة", "حذف العنصر", "تقطيع", "فيديو", "تعليق", "سطوع"],
      en: ["editor", "edit", "crop", "rotate", "draw", "text on photo", "emoji", "basket", "delete element", "trim", "video", "caption", "brightness"],
    },
  },
  {
    id: "status",
    ar:
      "الحالات: نص أو صورة أو فيديو، تختفي بعد 24 ساعة، ولا يراها إلا الأصدقاء. تُفتح من زر الحالات في قائمة المحادثات، ومنها أيضًا «حالتي» لإنشاء حالة جديدة.",
    en:
      "Statuses: text, photo or video, they disappear after 24 hours and only friends see them. Open them from the statuses button in the chat list, where My status creates a new one.",
    kw: {
      ar: ["حالة", "حالات", "ستوري", "ستاتوس", "24 ساعة"],
      en: ["status", "statuses", "story", "24 hours"],
    },
  },
  {
    id: "groups",
    ar:
      "المجموعات:\n" +
      "- مجموعات خاصة يُضاف إليها الأصدقاء فقط، وجروب عام للتعرف على أشخاص جدد.\n" +
      "- أدونات المجموعة: من يضيف الأعضاء، من يرسل الرسائل، من يرسل سجل الرسائل، من يعدّل الإعدادات، ومن يعيّن المشرفين (أي مشرف أو صاحب المجموعة)، والخادم يفرضها.\n" +
      "- لكل مجموعة مشرفون وصاحب مجموعة، ويمكن جعلها قناة يرسل فيها المشرفون فقط.\n" +
      "- الانضمام بكود: من قائمة المحادثات، محادثة جديدة ثم «انضم لجروب بكود».\n" +
      "- المجتمع: المجموعات التي تحمل اسم المجتمع نفسه تظهر مجمّعة تحت عنوانه في القائمة.\n" +
      "- مغادرة المجموعة أو حذفها لمنشئها، مع تأكيد.",
    en:
      "Groups:\n" +
      "- Private groups that only friends can be added to, and a global group for meeting new people.\n" +
      "- Group permissions: who adds members, who sends messages, who sends message history, who edits settings, and who appoints admins (any admin or the group owner); the server enforces them.\n" +
      "- Every group has admins and an owner, and it can be made a channel where only admins send.\n" +
      "- Joining by code: from the chat list, new chat, then Join a group with a code.\n" +
      "- Community: groups carrying the same community name appear grouped under it in the list.\n" +
      "- Leaving or deleting a group is confirmed first, and deleting is for its creator.",
    kw: {
      ar: ["مجموعة", "مجموعات", "جروب", "جروبات", "مشرف", "مشرفين", "أدونات", "أذونات", "قناة", "مجتمع", "كود الجروب", "انضم"],
      en: ["group", "groups", "admin", "admins", "permission", "permissions", "channel", "community", "join code", "join"],
    },
  },
  {
    id: "privacy",
    ar:
      "الخصوصية والأمان:\n" +
      "- التشفير التجريبي (E2EE): يُشفّر الرسائل النصية في المحادثات الخاصة فقط، ويُشغَّل من الملف الشخصي ثم الأمان. الصور والملفات والمجموعات غير مشفرة. المفتاح له نسخة احتياطية بكلمة مرور، ومن نسيها لا تُستعاد الرسائل المشفرة على جهاز جديد.\n" +
      "- قفل التطبيق: كود، وفتح بالبصمة إن أراد، ويُقفل بعد 20 ثانية في الخلفية. الاسترجاع بكلمات الاستعادة الاثنتي عشرة من بريد رَسْل، ويمكن تشغيل مسح الرسائل والأصدقاء بعد عدد محاولات خاطئة.\n" +
      "- قفل محادثة بعينها من قائمة المحادثات.\n" +
      "- الخصوصية: إخفاء متصل الآن، إخفاء آخر ظهور، إيقاف علامة القراءة، إخفاء الصورة عن غير الأصدقاء، منع إضافة الآخرين له في المجموعات، والمحظورون.\n" +
      "- صورة الملف الشخصي محمية من لقطات الشاشة.\n" +
      "- الإبلاغ: التقارير تصل إلى إدارة التطبيق فقط، والشخص لا يعلم بها.",
    en:
      "Privacy and security:\n" +
      "- Experimental encryption (E2EE): it encrypts text messages in private chats only, switched on from Profile then Security. Photos, files and groups are not encrypted. The key can be backed up with a password, and if that password is lost the encrypted messages cannot be restored on a new phone.\n" +
      "- App lock: a code, with fingerprint unlock if wanted, locking 20 seconds after the app goes to the background. Recovery is with the twelve recovery words from RASL MAIL, and messages and friends can be set to wipe after a number of wrong attempts.\n" +
      "- A single chat can be locked from the chat list.\n" +
      "- Privacy: hide online, hide last seen, turn off read receipts, hide the photo from non-friends, stop others adding you to groups, and the blocked list.\n" +
      "- The profile photo is protected from screenshots.\n" +
      "- Reports go to the app's admin only, and the person is not told.",
    kw: {
      ar: ["أمان", "خصوصية", "تشفير", "قفل", "بصمة", "محظور", "حظر", "إخفاء", "آخر ظهور", "متصل", "لقطات", "إبلاغ", "بلوك", "مسح"],
      en: ["security", "privacy", "encrypt", "encryption", "lock", "fingerprint", "blocked", "block", "hide", "last seen", "online", "screenshot", "report", "wipe"],
    },
  },
  {
    id: "look",
    ar:
      "المظهر واللغة:\n" +
      "- المظهر: فاتح أو داكن أو حسب النظام.\n" +
      "- لون التطبيق: خمسة ألوان، ويُطبَّق فورًا على التطبيق كله بما فيه الإشعارات والعلامة.\n" +
      "- لون فقاعة الرسائل التي ترسلها، وحجم الخط بأربعة أحجام، وخلفية المحادثة (نقش أو لون أو صورة من المعرض لكل المحادثات).\n" +
      "- اللغة: لغة الجهاز أو العربية أو الإنجليزية، وتُطبَّق فورًا على التطبيق كله.\n" +
      "- على التابلت شاشة مقسومة: القائمة والمحادثة جنبًا إلى جنب، في العرض فقط أو العرض والطول.",
    en:
      "Look and language:\n" +
      "- Theme: light, dark or follow the system.\n" +
      "- App colour: five colours, applied at once across the whole app including notifications and the logo.\n" +
      "- The bubble colour for messages you send, four font sizes, and a chat background (pattern, colour or a gallery photo for all chats).\n" +
      "- Language: device language, Arabic or English, applied to the whole app at once.\n" +
      "- On a tablet a split screen shows the list and the conversation side by side, in landscape only or in both orientations.",
    kw: {
      ar: ["مظهر", "لون", "ألوان", "داكن", "فاتح", "وضع ليلي", "خط", "حجم الخط", "خلفية", "لغة", "عربي", "إنجليزي", "تابلت", "شاشة مقسومة"],
      en: ["theme", "colour", "color", "dark", "light", "font", "background", "language", "arabic", "english", "tablet", "split screen"],
    },
  },
  {
    id: "backup",
    ar:
      "النسخ الاحتياطي والتخزين والتحديث:\n" +
      "- نسخة احتياطية من الرسائل في Google Drive داخل مجلد مخفي خاص بالتطبيق، تُستعاد عند تغيير الهاتف، وتكون مشفرة إذا كان التشفير مفعّلًا.\n" +
      "- شاشة التخزين تعرض الملفات المؤقتة والملصقات المحفوظة وأصوات الرسائل، ويمكن مسحها.\n" +
      "- بلا إنترنت: بعد التحميل تُفتح الصور والوسائط والملصقات والحالات دون اتصال؛ الحالات المنتهية تُحذف بعد 24 ساعة، ورسائل «مرة واحدة» لا تُحفظ.\n" +
      "- التحديث: يظهر إشعار بنسخة جديدة داخل التطبيق، ويُنزَّل ويُثبَّت فوق القديمة، وقد يطلب أندرويد السماح بالتثبيت من المصدر.",
    en:
      "Backup, storage and updates:\n" +
      "- A backup of messages in Google Drive inside a hidden folder that belongs to the app, restored when the phone changes, and encrypted when encryption is on.\n" +
      "- The storage screen shows temporary files, saved stickers and saved voice messages, and they can be cleared.\n" +
      "- Offline: once downloaded, photos, media, stickers and statuses open without a connection; expired statuses are deleted after 24 hours, and view-once media is never cached.\n" +
      "- Updates: a notice appears inside the app, the new version downloads and installs over the old one, and Android may ask to allow installing from this source.",
    kw: {
      ar: ["نسخ", "نسخة احتياطية", "باك اب", "درايف", "استرجاع", "تخزين", "مساحة", "تحديث", "أحدث نسخة", "تنزيل", "تثبيت", "أوفلاين", "بدون نت"],
      en: ["backup", "back up", "back-up", "drive", "restore", "storage", "space", "update", "latest version", "download", "install", "offline"],
    },
  },
  {
    id: "ai",
    ar:
      "المساعد الذكي نفسه:\n" +
      "- داخل التطبيق محادثة مستقلة مع المساعد، لها تاريخ محادثات بعناوين.\n" +
      "- السؤال بالكتابة أو بالصوت، مع تحويل الكلام إلى نص، ويمكن إرسال صورة لتحليلها.\n" +
      "- يمكن قراءة الرد بصوت مسموع، وإجراء مكالمة صوتية مع المساعد تُحفظ بعدها كمحادثة.\n" +
      "- يعمل على Groq بالمجان، وحد الاستخدام 100 طلب في اليوم للحساب كله، ويظهر عدد الطلبات المتبقية.\n" +
      "- الترجمة داخل التطبيق تستخدم المساعد نفسه.",
    en:
      "The in-app assistant itself:\n" +
      "- A separate conversation with the assistant inside the app, with a history of titled chats.\n" +
      "- Ask by typing or by voice, with speech turned into text, and a photo can be sent for analysis.\n" +
      "- Replies can be read aloud, and a voice call with the assistant can be made and is saved afterwards as a chat.\n" +
      "- It runs on Groq for free, the limit is 100 requests a day for the whole account, and the remaining count is shown.\n" +
      "- Translation inside the app uses the same assistant.",
    kw: {
      ar: ["مساعد", "ذكاء اصطناعي", "المساعد الذكي", "اسأل", "صوت المساعد", "قراءة", "ترجمة", "حد", "طلبات", "جروك", "مساعدك"],
      en: ["assistant", "ai", "ask you", "voice assistant", "read aloud", "translate", "limit", "requests", "groq"],
    },
  },
  {
    id: "mail",
    ar:
      "تطبيق بريد رَسْل:\n" +
      "- تطبيق منفصل اسمه بريد رَسْل (RASL MAIL) يستقبل أكواد التحقق، وليس بريدًا إلكترونيًا حقيقيًا: عناوينه تعمل داخل منظومة رَسْل فقط.\n" +
      "- منه تُنشأ الحسابات، وفيه كلمات الاستعادة الاثنتا عشرة التي تُستخدم لاسترجاع قفل التطبيق وكلمة المرور.\n" +
      "- تنبيهات الأكواد تصل عبر خدمة تعمل في الخلفية، ويُفضَّل استثناء التطبيق من تحسين البطارية.\n" +
      "- له موقع ويب ونسخة لنظام ويندوز.",
    en:
      "The RASL MAIL app:\n" +
      "- A separate app called بريد رَسْل (RASL MAIL) that receives verification codes; it is not real email, and its addresses work only inside the RASL world.\n" +
      "- Accounts are created there, and it holds the twelve recovery words used to recover the app lock and the password.\n" +
      "- Code alerts arrive through a background service, and the app should be excluded from battery optimisation.\n" +
      "- It also has a web version and a Windows version.",
    kw: {
      ar: ["بريد", "بريد رسل", "ميل", "ايميل", "كود التحقق", "أكواد", "كلمات الاستعادة", "استعادة"],
      en: ["mail", "rasl mail", "email", "verification code", "codes", "recovery words", "recovery"],
    },
  },
  {
    id: "other",
    ar:
      "خارج الهاتف:\n" +
      "- الويب: موقع رَسْل يعمل كجهاز مرتبط مثل واتساب ويب، يستقبل الرسائل بنفسه، ويحتاج ربطًا من الهاتف. الأجهزة المربوطة تُدار من الملف الشخصي ثم الأمان.\n" +
      "- نسخة سطح مكتب لنظام ويندوز.\n" +
      "- التنزيل من صفحة الإصدارات الرسمية على GitHub، ورَسْل يُحدَّث من داخله.",
    en:
      "Beyond the phone:\n" +
      "- The web: the RASL site works as a linked device like WhatsApp Web, receives messages itself, and needs linking from the phone. Linked devices are managed from Profile then Security.\n" +
      "- A desktop version for Windows.\n" +
      "- Downloads come from the official GitHub releases page, and RASL updates itself from inside the app.",
    kw: {
      ar: ["ويب", "موقع", "متصفح", "كمبيوتر", "حاسوب", "ويندوز", "ديسكتوب", "جهاز مرتبط", "جيت هاب"],
      en: ["web", "website", "browser", "computer", "pc", "windows", "desktop", "linked device", "github"],
    },
  },
  {
    id: "faq",
    ar:
      "أعطال شائعة وحلولها:\n" +
      "- كود التحقق لم يصل: تأكد من تثبيت تطبيق بريد رَسْل وتسجيل الدخول فيه بالبريد نفسه، ثم أعد المحاولة.\n" +
      "- لا يستطيع الإرسال: عليه تعيين اسم مستخدم أولًا، وأن يكون الطرف الآخر صديقًا.\n" +
      "- التحديث لا يُثبَّت: اسمح لأندرويد بالتثبيت من المصدر، ثم أعد المحاولة.\n" +
      "- «الطرف الآخر غير متاح للمكالمات»: عليه فتح التطبيق مرة واحدة بعد التثبيت.\n" +
      "- القراءة الصوتية لا تعمل: قد لا يكون على الهاتف صوت إنجليزي مثبت، أو انتهى حد Groq اليومي.\n" +
      "- الترجمة فشلت: أعد المحاولة بعد قليل، فقد يكون حد الاستخدام اليومي انتهى.\n" +
      "- التطبيق يطلب كودًا كل مرة: التحقق بخطوتين إجباري عند الدخول من جهاز جديد.\n" +
      "- رسالة تظهر بعلامة ساعة: لا يوجد اتصال، وتُرسل تلقائيًا عند عودته.",
    en:
      "Common problems and fixes:\n" +
      "- The verification code did not arrive: make sure the RASL MAIL app is installed and signed in with the same email, then try again.\n" +
      "- Someone cannot send: they must set a username first, and the other person must be a friend.\n" +
      "- The update will not install: allow Android to install from this source, then try again.\n" +
      "- \"The other side can't take calls right now\": they need to open the app once after installing.\n" +
      "- Read aloud does not work: the phone may have no English voice installed, or the daily Groq limit is used up.\n" +
      "- Translation failed: try again shortly; the daily limit may be used up.\n" +
      "- The app asks for a code every time: two-step verification is mandatory when signing in on a new device.\n" +
      "- A message shows a clock: there is no connection, and it sends itself when the connection returns.",
    kw: {
      ar: ["مش شغال", "لا يعمل", "مشكلة", "عطل", "خطأ", "لم يصل", "ماوصلش", "فشل", "بطيء", "متوقف", "حل", "ليه"],
      en: ["not working", "problem", "issue", "error", "did not arrive", "didn't arrive", "failed", "slow", "stuck", "fix", "why"],
    },
  },
];

// تبسيط النص للمطابقة: تشكيل وألف وتاء مربوطة وحروف كبيرة.
function norm(s) {
  return String(s || "")
    .toLowerCase()
    .replace(/[\u064B-\u0652\u0670\u0640]/g, "")
    .replace(/[إأآا]/g, "ا")
    .replace(/ى/g, "ي")
    .replace(/ة/g, "ه")
    .replace(/\s+/g, " ");
}

function isAssistantRequest(systemText) {
  // رسالة النظام بتاعة المساعد فيها اسم التطبيق. طلبات الترجمة وعناوين المحادثات
  // ما فيهاش الاسم، فمش بنحقن فيها القاعدة (توفير في التوكنز ومنع أي تشويش).
  return /RASL|رَسْل|رسل/i.test(String(systemText || ""));
}

/**
 * ترجع نص المعرفة اللي يتحط في رسالة النظام، أو "" لو الطلب مش طلب مساعد.
 * @param {string} userText آخر رسالة من المستخدم
 * @param {string} systemText رسالة النظام الجاية من التطبيق
 */
export function buildKnowledge(userText, systemText) {
  if (!isAssistantRequest(systemText)) return "";
  const lang = /[\u0600-\u06FF]/.test(String(systemText || "")) ? "ar" : "en";
  const q = norm(userText);

  const scored = SECTIONS.map((s) => {
    let score = 0;
    for (const k of s.kw[lang]) {
      const nk = norm(k);
      if (!nk) continue;
      // الكلمات اللاتينية القصيرة (زي ai) بتتقارن كلمة كاملة عشان ما تتلاقطش جوه كلمة تانية،
      // والعربي بيتقارن كجزء من النص.
      const ascii = /^[a-z0-9 .'-]+$/.test(nk);
      const hit = ascii
        ? new RegExp("(^|[^a-z0-9])" + nk.replace(/[.*+?^${}()|[\]\\]/g, "\\$&") + "([^a-z0-9]|$)").test(q)
        : q.includes(nk);
      if (hit) score += nk.length > 3 ? 2 : 1;
    }
    return { s, score };
  })
    .filter((x) => x.score > 0)
    .sort((a, b) => b.score - a.score);

  let out = CORE[lang];
  let used = 0;
  for (const { s } of scored) {
    if (used >= MAX_SECTIONS) break;
    const block = "\n\n" + s[lang];
    if (out.length + block.length > MAX_CHARS) continue;
    out += block;
    used++;
  }
  return out;
}

export const KNOWLEDGE_SECTION_IDS = SECTIONS.map((s) => s.id);
export const KNOWLEDGE_SECTIONS = SECTIONS;
export const KNOWLEDGE_CORE = CORE;
