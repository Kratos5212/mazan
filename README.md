# מאזן · Mazan

**ניהול שעות עבודה, שכר ותשלומים לפי חוק העבודה בישראל.** בעברית ובאנגלית.
Track work hours, pay and monthly payments under Israeli labor law, in Hebrew or English.

<p>
<img src="docs/screenshots/02_home.png" width="200" alt="Home">
<img src="docs/screenshots/04_pay.png" width="200" alt="Pay">
<img src="docs/screenshots/12_payslip_check.png" width="200" alt="Payslip check">
<img src="docs/screenshots/payments_cheques.png" width="200" alt="Payments and cheques">
</p>

---

## 📲 להתקנה · Get the app

### אייפון (וכל טלפון או מחשב) · iPhone (and any phone or computer)

**👉 [mazanapp.netlify.app](https://mazanapp.netlify.app)**

1. פותחים את הקישור ב-**Safari**
2. לוחצים על כפתור השיתוף ⬆️ ← **"הוסף למסך הבית"**
3. האפליקציה תופיע על המסך כמו כל אפליקציה, ועובדת גם בלי אינטרנט

Open the link in **Safari** → tap Share ⬆️ → **Add to Home Screen**. It runs like an app and works offline.
On Android or a computer, the same link works in Chrome too.

### אנדרואיד · Android

**👉 [הורדת האפליקציה · Download the APK](https://github.com/Kratos5212/mazan/raw/main/download/mazan.apk)**

1. מורידים את הקובץ בטלפון ופותחים אותו
2. אם מופיעה בקשה, מאשרים "התקנה ממקורות לא ידועים" לדפדפן
3. מתקינים ופותחים

Download on the phone, open it, allow "install unknown apps" for your browser if asked, then install.
This is a test build, so Android may show a warning (it isn't from the Play Store).

---

## ✨ מה יש באפליקציה · Features

- **משמרות ושעות** – שעות נוספות 125% / 150%, שבת וחג, משמרות לילה, הפסקות
- **כמה עבודות** – שעתי, חודשי או גלובלי, היקף משרה, עבודה ראשית ומשנית
- **חישוב שכר** – ברוטו, מס הכנסה לפי נקודות זיכוי, ביטוח לאומי ומס בריאות, פנסיה וקרן השתלמות, נסיעות
- **מפרעות** – רישום ידני לפני שהתלוש יוצא, בלי ספירה כפולה כשהתלוש מגיע
- **ארוחות, בונוסים ונסיעות חודשיות** – ניכוי ארוחות לפי משמרת או חודשי, בונוס קבוע, נסיעות בסכום קבוע
- **בדיקת תלוש** – השוואה שורה-שורה: ברוטו, שכר נטו, נטו לתשלום, מסים, פנסיה והפרשות מעסיק, נסיעות, בונוס, ארוחות, ויתרות חופשה ומחלה
- **תשלומים** – חשבונות, ביטוחים, מסים ומקדמות, שכר דירה בצ'קים עם מעקב מספרי צ'קים ותזכורת כשנגמרים
- **ייבוא חכם** – סורקים תלושים ומסמכים (עד 20 קבצים) והאפליקציה מעדכנת לבד את ההגדרות: תעריף, נסיעות, פנסיה, נקודות זיכוי ועוד
- **ייבוא משמרות מאפליקציה אחרת** – משתפים את קובץ הגיבוי (למשל ‎.myshifts של "המשמרות שלי") ישירות למאזן, וכל השעות הקודמות נכנסות
- **גיבוי ושחזור**, ייצוא ליומן, מצב כהה

Shifts with overtime, Shabbat/holiday and night rates · multiple jobs · net pay with income tax, Bituah Leumi, health tax, pension and study fund · salary advances counted once · meals, fixed bonus and monthly travel · line-by-line payslip checker · import past shifts from another shift app's backup file · bills, insurance, taxes and rent by cheque with cheque tracking · AI import of payslips and documents that updates your settings automatically · backup, calendar export, dark mode.

### ייבוא חכם · AI import

הייבוא משתמש ב-Google Gemini עם **מפתח אישי וחינמי**:
1. נכנסים ל-[aistudio.google.com/apikey](https://aistudio.google.com/apikey) ויוצרים מפתח
2. מדביקים אותו באפליקציה: הגדרות ← ייבוא חכם

The AI import uses your own free Google Gemini key: create one at the link above and paste it in Settings.

### פרטיות · Privacy

כל הנתונים נשמרים **רק בטלפון שלך**. אין שרת ואין חשבון. בייבוא חכם, הקובץ נשלח ישירות ל-Google Gemini עם המפתח שלך.

All data stays on your device: no server, no account. With AI import, the file goes straight to Google Gemini using your own key.

> החישובים הם הערכה ואינם ייעוץ משפטי או מס. Calculations are estimates, not legal or tax advice.

---

## 🛠️ למפתחים · For developers

| Folder | What |
| --- | --- |
| `app/` | Android app: Kotlin, Jetpack Compose, Room |
| `web/` | iPhone / web app (PWA): Preact, TypeScript, Vite |
| `tools/` | Shared Hebrew/English strings and generators |
| `download/` | Ready-built Android APK and web zip |

**Web app**
```bash
cd web && npm install && npm run dev
```
Tests: `npm test` · Production build: `npm run build` (output in `web/dist`).

**Android app**
```bash
./gradlew assembleDebug
```
Tests: `./gradlew testDebugUnitTest`. Needs JDK 17 and the Android SDK.

**Strings** live in `tools/strings_he.py` and `tools/strings_en.py`. After changing them, regenerate with `tools/gen_strings.py` (Android) and `tools/gen_web_strings.py` (web).

**Auto-deploy:** `netlify.toml` is included. Connect this repo in Netlify (Add new site → Import from Git) and the live app rebuilds on every push.
