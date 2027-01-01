# 拍照翻译测试集：文字内容规格（每种语言一个 JSON）

文件：tests/ocr/content/<lang>.json，lang ∈ zh en ja vi th lo ko hi ms。UTF-8，合法 JSON（写完用 python3 -c "import json;json.load(open(...))" 校验）。

内容必须是**该语言母语者真实会看到的**：当地真实菜名/价格写法/货币、当地公文与合同惯用语，不是从中文硬翻过去的。
参考译文 refs：外文内容给 "zh"（地道中文，菜名用中国人看得懂的通行译法，必要时括注做法，如 "冬阴功（酸辣虾汤）"）；
中文内容（zh.json）给 "en" "vi" "th" "lo" "ja" 五种（菜单每条都给五种；文档、合同给 "en" "vi" "th" 三种即可）。
忠实翻译：不漏译、不加戏、数字/金额/日期/条款号逐一保留。

```json
{
  "lang": "th",
  "menus": [
    {
      "id": "th-menu-1", "scene": "street|restaurant|cafe|nightlife",
      "title": "ร้านอาหาร...", "refs": {"zh": "..."},
      "sections": [
        {"name": "อาหารจานเดียว", "refs": {"zh": "单盘饭"},
         "items": [
           {"name": "ข้าวผัดกะเพราหมูสับ ไข่ดาว", "desc": "(可选，短描述)", "price": "60",
            "refs": {"zh": "打抛猪肉末炒饭加煎蛋"}, "desc_refs": {"zh": "..."}}
         ]}
      ],
      "notes": [{"text": "ราคานี้รวม VAT แล้ว", "refs": {"zh": "价格已含增值税"}}]
    }
  ],
  "docs": [
    {"id": "th-doc-1", "kind": "notice|manual|letter|sign|form",
     "pages": [[{"type": "heading|para|list", "text": "...", "refs": {"zh": "..."}}]]}
  ],
  "contracts": [
    {"id": "th-contract-1", "kind": "lease|employment|sale|service",
     "pages": [[{"type": "title|heading|clause|para|sign", "num": "ข้อ 1", "text": "...", "refs": {"zh": "..."}}]]}
  ]
}
```

数量（每种语言）：
- menus：4 份。① 街边/小吃（价格牌风格，10–15 条，短）② 正餐餐厅（3–4 个分类，共 18–25 条，部分带一行描述）③ 咖啡/甜品/饮品（10–15 条，含规格如 大杯/中杯、加料）④ 夜生活场景（酒吧酒水单、按摩/水疗价目表、或日本情人旅馆“休憩/宿泊”价目——选当地真实常见的一种；成人向但写实，可有暧昧的鸡尾酒名、“全身油压”“鸳鸯浴”这类真实价目用词，不写露骨性描写），8–15 条。价格用当地写法（฿ / ₫ / ₭ / ¥ / ₩ / ₹ / RM / $ / 元）。
- docs：3 份。① 告示/通知（1 页，标题+3–6 段/条）② 产品说明书或酒店/租房入住须知（2 页，每页 6–10 个块）③ 正式信函或公文/医院就诊须知（1 页）。
- contracts：2 份，各 2–3 页（多页文档测试），每页 8–14 个块，每个条款 1–4 句，含条款编号、金额、日期、违约责任、签字栏。合同类型选：房屋租赁 + 劳动/服务合同（或买卖合同）。
- 中文 zh.json 同样数量；hi/ms/ko 可以少一点（menus 3 份不含夜生活亦可、docs 2 份、contracts 1 份 2 页）。

单个 text 字段不要超过 220 个字符（长条款拆成多个块，同一 num 可重复）。不要用 emoji。
