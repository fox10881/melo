# 🚗 Melo Fox Edition — The Car Release 🎵

A personal fork of **Melo**, rebuilt from the ground up for car head units — with three headline features you won't find anywhere else!

---

## 🎛️ Car Dashboard Themes — 10 dashboards that breathe with the music!

A new **"Car screen style"** setting under Appearance → Now Playing. Ten complete themes, all reacting to sound **in real time** through genuine FFT audio analysis — not fake motion!

### 🏁 Speedometer Dials — album art inside a real gauge

| Theme | Look |
|---|---|
| **Redline** | Sport tachometer: red needle, redline zone above 200 km/h |
| **Neon Night** | Glowing cyan → purple neon arc on deep midnight blue |
| **Chrome Classic** | Silver metal bezel, amber needle — timeless analog style |
| **Amber Retro** | Single warm amber monochrome — pure seventies mood |
| **Emerald HUD** | Segmented green → teal blocks lighting up with speed |

Every dial's outer rim became a **circular audio spectrum** — 56 radial bars dancing inward with bass and treble, plus a needle tip that pulses with the beat.

### 🌌 Full Scenes — completely different layouts

| Theme | The Experience |
|---|---|
| **Aurora Flow** | Four aurora ribbons waving behind the floating cover — each ribbon rides a different frequency range |
| **Spectrum Wall** | A 32-bar analyzer wall (green → yellow → red) with glowing peaks and a giant digital speed readout |
| **Vinyl Deck** | The cover spins as a real record **only while playing** — grooves, rotating sheen, brass spindle |
| **Orbit** | Three plasma rings counter-rotating around the cover, each igniting with a third of the spectrum |
| **Night Drive** | A perspective night road rushing toward you at your car's speed — plus **a car with burning tail lights** swaying to the music 🚙💨 |

### 🧭 In every theme
- **Live GPS speed** while driving
- **Compass heading** (GPS course while moving, device sensor at rest)
- **Clock** in your device's own 12/24-hour format
- Permissions asked **only once** — decline and the themes still animate softly without data

---

## 📥 Smart Downloads from cache — zero duplicated bytes!

Tracks you **actually listened to** that finished caching appear in **Downloads** automatically — **without copying a single byte** (same cache file, just a flag):

- ✅ **Toggle switch** on the Recent Audio Cache screen — checks every 30 s
- ✅ **Manual button** "List N complete in Downloads" for a one-tap batch
- ✅ **Smart**: preloaded tracks you never played are never promoted
- ✅ If the cache evicts a file (size cap), it vanishes from Downloads too
- ✅ Your deletions are respected — they never auto-return unless you re-add them
- ✅ Pressing Download upgrades one to a real download **instantly** (reads from cache, no internet!)

---

## 📱 Car head-unit navigation fix

The classic problem: the bottom navigation bar hides behind the car-system bar on portrait panels (like 768×1024). Two-layer fix:

- **Expanded inset reading** (4 inset types instead of 1) — covers head units that report their bar under unusual types
- **Manual "Extra lift" slider** (0–128 dp) in Settings → Navigation Bar — for panels that report nothing at all

---

## 🛠️ Extra polish

- **Diagnostic log**: real ~1 MB byte cap (was just 300 lines) + full download lifecycle events
- **Location permission**: works on API 33+ (modern head units)
- **Larger album art** inside themes — the swipe-to-skip area is as wide as before
- **Real titles**: unnamed cache records get their names from listening history

---

## 📲 Install — two APKs, pick yours:

| File | Package ID | Install |
|---|---|---|
| ⭐ **`melo-v1.0.0-fox-sidecar.apk`** | `in.melo.test` | Installs **alongside the official app** as a separate app — try it without removing anything! |
| **`melo-v1.0.0-fox.apk`** | `in.melo` | Replaces the official build — **uninstall the official first** (different signature) |

> ⚠️ **Note**: debug signature — official Play Store updates won't install over this build. Each copy keeps its own account and data.

---

<details>
<summary><b>🇸🇦 الوصف بالعربية — اضغط هنا</b></summary>

# 🚗 ميلو نسخة فوكس — إصدار السيارة 🎵

فورك خاص من **Melo** الرسمي، معدّل من الصفر لشاشات السيارة — مع ثلاث ميزات كبيرة ما تلقاها في أي نسخة ثانية!

## 🎛️ ثيمات السيارة — 10 لوحات قيادة تتنفس مع الموسيقى!

خيار جديد **"Car screen style"** في الإعدادات ← المظهر. عشرة ثيمات كاملة، كلها تتفاعل مع الصوت **لحظة بلحظة** عبر تحليل FFT حقيقي للصوت (مش حركة وهمية!):

### 🏁 عدادات السرعة — صورة الألبوم داخل عداد حقيقي

| الثيم | الشكل |
|---|---|
| **Redline** | عداد رياضي بإبرة حمراء ومنطقة حمراء فوق 200 كم/س |
| **Neon Night** | قوس نيون متوهج سماوي → بنفسجي على أزرق ليلي |
| **Chrome Classic** | إطار معدني فضي وإبرة كهرمانية — ستايل كلاسيكي |
| **Amber Retro** | كهرماني أحادي دافئ على أسود — مزاج سبعينيات |
| **Emerald HUD** | قطع رقمية خضراء → فيروزية تشتعل مع السرعة |

الحلقة الخارجية حول كل عداد صارت **طيف صوتي دائري** — 56 عموداً شعاعياً يقفز ويرقص مع الباس والتريبل، ونقطة الإبرة تنبض مع الإيقاع.

### 🌌 مشاهد كاملة — تصاميم مختلفة كلياً

| الثيم | التجربة |
|---|---|
| **Aurora Flow** | أربعة أشرطة شفق قطبي تتموج خلف الغلاف العائم — كل شريط يتبع منطقة تردد مختلفة |
| **Spectrum Wall** | جدار محلل صوتي من 32 عموداً (أخضر → أصفر → أحمر) بقمم مضيئة وسرعة رقمية ضخمة |
| **Vinyl Deck** | الغلاف يدور كأسطوانة حقيقية **فقط أثناء التشغيل** — أخاديد ولمعان دوّار ومحور ذهبي |
| **Orbit** | ثلاث حلقات بلازما تدور باتجاهات مختلفة حول الغلاف، كل حلقة تشتعل بثلث الطيف |
| **Night Drive** | طريق ليلي بمنظور ثلاثي الأبعاد ينطلق نحوك بسرعة سيارتك + **سيارة بإنارة مشتعلة** تتمايل مع الموسيقى 🚙💨 |

### 🧭 في كل ثيم
- **سرعة GPS حية** تتحدث أثناء القيادة
- **اتجاه البوصلة** (من GPS أثناء الحركة، ومن حساس الجهاز عند الوقوف)
- **الساعة** بتنسيق جهازك
- أذونات تُطلب **مرة واحدة فقط** — لو رفضت، الثيمات تشتغل بحركة ناعمة بدون بيانات

## 📥 التحميلات الذكية من الكاش — صفر بايتات مكررة!

الأغاني اللي **سمعتها فعلاً** واكتمل تحميلها في الكاش تظهر تلقائياً في **Downloads** — **بدون نسخ بايت واحد**:

- ✅ **مفتاح تفعيل** في شاشة Recent Audio Cache — يفحص كل 30 ثانية
- ✅ **زر يدوي** لنقل القائمة دفعة واحدة
- ✅ **ذكي**: ما يرقّي الأغاني المحمّلة مسبقاً اللي ما سمعتها أبداً
- ✅ لو حذفها الكاش تختفي من التحميلات، وحذفك اليدوي محترم
- ✅ الضغط على Download يرقّيها لتحميل حقيقي فوري بدون إنترنت

## 📱 إصلاح شريط التنقل على شاشات السيارة

- قراءة موسّعة للـ insets (4 أنواع بدل واحد) + سلايدر يدوي **"Extra lift"** (0-128dp)

## 🛠️ تحسينات إضافية

سجل تشخيص بحد 1MB مع أحداث التحميلات، إذن الموقع على API 33+، وصور ألبوم أكبر لمساحة تمرير أوسع.

## 📲 التثبيت

- ⭐ **`melo-v1.0.0-fox-sidecar.apk`** — يتثبت **بجانب الرسمي** كتطبيق مستقل
- **`melo-v1.0.0-fox.apk`** — يستبدل الرسمي (**احذف الرسمي أولاً**)

> ⚠️ التوقيع debug — التحديثات الرسمية ما تتثبت فوقه.

</details>

---

*built with love on a fork of [aarush-io/melo](https://github.com/aarush-io/melo)* 🛠️
