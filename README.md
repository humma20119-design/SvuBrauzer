# SvuBrauzer

Android uchun shaxsiy brauzer: **GeckoView** (Firefox dvigateli) + to'liq avtomatlashtirish.

## Interfeys (0.2)

- Qorong'i mavzu, pastki panel: ◀ ▶ ⌂ **⚡** [tablar]
- **⚡ Asboblar paneli**: sahifadan qidirish, xatcho'p, kompyuter rejimi, skrinshot, sahifa kodi,
  nusxalash/ulashish, reklama bloklash (bloklanganlar soni bilan), tungi rejim, maxfiy tab,
  alohida akkaunt, cookie'lar, tarmoq kuzatuvi, ssenariylar, **user skriptlar**, **JS konsol**,
  jurnal, masofaviy boshqaruv, tarix, sozlamalar (bosh sahifa, qidiruv tizimi, User-Agent, ma'lumotlarni tozalash)
- Tablar paneli: har bir akkaunt o'z rangida, maxfiy tablar binafsha
- Tablar tugmasini uzoq bosish — yangi tab; 🔒 belgisini bosish — sayt ma'lumoti
- **User skriptlar**: sayt andozasi (`*kundalik.com*`) bo'yicha har bir sahifa ochilganda JS kod avtomatik ishlaydi

## Avtomatlashtirish imkoniyatlari

- Tablar, `target=_blank` / `window.open` oynalari yangi tabda ochiladi
- **Alohida akkauntlar**: har bir tab o'z `context`'i bilan (cookie va loginlar bir-biriga aralashmaydi)
- **Ssenariy dvigateli** (JSON): bosish, yozish, o'qish, jadval ma'lumotlarini yig'ish, shartlar, sikllar, qayta urinish, ichki ssenariylar
- Sahifa ichida JS (`js` — kengaytma muhitida, `pageJs` — sahifaning o'z muhitida)
- **Tarmoq**: rasm/shrift/reklamani bloklash, sarlavha qo'shish, so'rovlarni kuzatish, cookie o'qish/yozish
- Skrinshot → `Pictures/AvtoBrauzer`
- **Jadval**: ssenariy har N daqiqada (kamida 15) ilova yopiq bo'lsa ham ishlaydi
- **Accessibility**: brauzerdan tashqarida — boshqa ilovalarda bosish, ekranni o'qish, svayp
- **Masofaviy boshqaruv**: telefonni Wi-Fi orqali boshqa kompyuterdan (Surface) HTTP orqali boshqarish
- Natijalar: `Android/data/uz.avtobrauzer/files/results/*.json`

## Yig'ish (APK olish)

### 1-yo'l: GitHub Actions (kompyuter kuchsiz bo'lsa tavsiya)
1. GitHub'da yangi repo oching va shu papkani yuklang (`git push`).
2. **Actions** bo'limida "APK yig'ish" avtomatik ishga tushadi (~10–15 daqiqa).
3. Tugagach, **Artifacts → AvtoBrauzer-apk** ni yuklab oling.
4. Telefoningiz uchun `app-arm64-v8a-debug.apk` ni o'rnating (eski 32-bitli telefonlarda `armeabi-v7a`).

### 2-yo'l: Android Studio
Loyihani oching → Android Studio Gradle'ni o'zi sozlaydi → **Build → Build APK(s)**.
(Android Studio uchun 8 GB RAM tavsiya etiladi.)

## Birinchi ishga tushirish
1. Ilovani oching, bildirishnomalarga ruxsat bering.
2. **⋮ → Ssenariylar → misol-qidiruv** — ishlashini tekshiring. Pastda jurnal chiqadi.
3. Tizim darajasidagi amallar (`sys...`) kerak bo'lsa: **⋮ → Accessibility sozlamalari → AvtoBrauzer → yoqish**.
   Android 13+ da avval: *Sozlamalar → Ilovalar → AvtoBrauzer → ⋮ → Cheklangan sozlamalarga ruxsat*.

## Ssenariy misoli

```json
{
  "context": "akkaunt1",
  "vars": { "login": "...", "parol": "..." },
  "steps": [
    { "do": "block", "patterns": ["type:image|font|media"] },
    { "do": "open", "url": "https://sayt.uz/login" },
    { "do": "type", "sel": "#login", "text": "{{login}}" },
    { "do": "type", "sel": "#parol", "text": "{{parol}}", "enter": true },
    { "do": "waitFor", "sel": "text=Chiqish", "timeout": 15000 },
    { "do": "readAll", "sel": "table tr", "fields": { "ism": "td:nth-child(1)", "ball": "td:nth-child(2)" }, "save": "jadval" },
    { "do": "forEach", "list": "{{jadval}}", "as": "q", "steps": [
      { "do": "if", "cond": { "lt": ["{{q.ball}}", 60] }, "then": [
        { "do": "log", "text": "Past ball: {{q.ism}} — {{q.ball}}" }
      ]}
    ]},
    { "do": "saveFile", "name": "natija.json", "text": "{{jadval}}" },
    { "do": "notify", "text": "Tayyor: {{jadval.length}} qator" }
  ]
}
```

Barcha buyruqlar ro'yxati ilovada: ssenariy muharriridagi **?** tugmasi.

## Masofaviy boshqaruv (Surface'dan)

Telefonda: **⋮ → Masofaviy boshqaruv: yoqish**. Manzil va token ko'rsatiladi.
Telefon va Surface bitta Wi-Fi'da bo'lishi kerak.

```bash
T=TOKEN; A=http://192.168.1.50:8765

curl -H "X-Token: $T" $A/status
curl -H "X-Token: $T" $A/scenarios
curl -H "X-Token: $T" -X POST $A/run/misol-qidiruv
curl -H "X-Token: $T" -X POST $A/run -d '{"steps":[{"do":"open","url":"https://example.com"},{"do":"read","sel":"h1","save":"h"}]}'
curl -H "X-Token: $T" -X POST $A/save/yangi --data-binary @yangi.json
curl -H "X-Token: $T" -X POST $A/stop
```

Python'dan:

```python
import requests
A, T = "http://192.168.1.50:8765", "TOKEN"
r = requests.post(f"{A}/run", headers={"X-Token": T}, json={
    "steps": [{"do": "open", "url": "https://example.com"},
              {"do": "read", "sel": "h1", "save": "h"}]})
print(r.json()["vars"])
```

## Cheklovlar

- CAPTCHA va bot himoyasini aylanib o'tish yo'q.
- Kengaytma `about:` sahifalari va ba'zi himoyalangan Mozilla sahifalarida ishlamaydi.
- `cookies` buyrug'i asosiy context bilan ishlaydi.
- Skrinshot uchun ilova ekranda ochiq bo'lishi kerak (jadvaldagi fon rejimida ishlamaydi).
- Jadvaldagi bitta ishga tushirish Android tomonidan ~10 daqiqa bilan cheklangan.
- Parollarni ssenariyda saqlasangiz, ular ilova ichida ochiq matn ko'rinishida turadi.
- `alert`/`confirm` oynalari avtomatik yopiladi; fayl tanlash oynasi hali qo'llab-quvvatlanmaydi.
- Masofaviy server faqat token bilan ishlaydi — tokenni hech kimga bermang va umumiy Wi-Fi'da yoqmang.
