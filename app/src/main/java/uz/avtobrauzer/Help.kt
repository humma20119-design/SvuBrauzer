package uz.avtobrauzer

object Help {
    const val TEMPLATE = """{
  "vars": { "soz": "salom" },
  "steps": [
    { "do": "open", "url": "https://html.duckduckgo.com/html/?q={{soz|url}}" },
    { "do": "waitFor", "sel": ".result__a" },
    { "do": "read", "sel": ".result__a", "save": "birinchi" },
    { "do": "log", "text": "Birinchi natija: {{birinchi}}" }
  ]
}"""

    const val TEXT = """SSENARIY TUZILISHI
{ "vars": {...}, "context": "akkaunt1", "steps": [ ... ] }
context — alohida cookie/login bilan yangi tab.

HAR QADAMDA:
 "save": "nom"     natijani o'zgaruvchiga
 "retry": 3        xatoda qayta urinish
 "optional": true  xato bo'lsa o'tkazib yuborish
 "timeout": 20000  ms

SELEKTORLAR (sel):
 "#id .class"        CSS
 "text=Kirish"       matn bo'yicha
 "xpath=//button"    XPath
 "iframe >>> .btn"   iframe/shadow ichiga
 "index": 2          nechanchi element (-1 oxirgi)

NAVIGATSIYA:
 open url | back | forward | reload
 waitLoad | sleep ms | waitFor sel | waitGone sel
 userAgent value

SAHIFA:
 click sel [waitLoad:true]
 type sel text [clear:false] [enter:true] [delay:80]
 select sel value | check sel [value:false]
 hover sel | focus sel | scroll [sel | y:"bottom"]
 read sel [attr: text|value|html|href|...]
 readAll sel [attr] [limit] [fields:{nom:{sel,attr}}]
 count sel | exists sel | info | html [sel]
 js code      (kengaytma muhitida, await mumkin)
 pageJs code  (sahifaning o'z muhitida)
 screenshot name  -> Pictures/AvtoBrauzer

O'ZGARUVCHILAR:
 set var value | inc var [by] | append var value
 {{nom}}  {{a.b}}  {{list[0]}}  {{list.length}}
 filtrlar: {{x|url}} |trim |upper |lower |json |digits
 tayyor: {{url}} {{title}} {{now}} {{date}}

BOSHQARUV:
 if cond then [...] else [...]
 repeat times steps [as:"i"]
 while cond steps [max]
 forEach list steps [as:"item"]  (+ item_i)
 break | stop | fail text
 try steps catch [...]   ({{error}})
 run name   (boshqa ssenariyni chaqirish)

SHARTLAR (cond):
 {"exists":sel} {"notExists":sel} {"js":"..."}
 {"eq":[a,b]} {"ne":[a,b]} {"gt":[a,b]} {"lt":[a,b]}
 {"contains":[a,b]} {"urlContains":"..."} {"var":"x"}
 {"not":{...}} {"and":[...]} {"or":[...]}

TABLAR:
 tab action:new [url] [context] | switch index
 tab action:last | tab action:close

TARMOQ:
 block patterns:["type:image|font","*://*.ads.com/*","re:..."]
 unblock | headers headers:{...} | netlog [on:false]
 cookies action:get|set|clear url [name value]

TIZIM (Accessibility kerak):
 sysClick text | sysTap x y | sysSwipe x1 y1 x2 y2
 sysBack | sysHome | sysRead

BOSHQA:
 log text | notify text [title]
 saveFile name text [append:true]"""
}
