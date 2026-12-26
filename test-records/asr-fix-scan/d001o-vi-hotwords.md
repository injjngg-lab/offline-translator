# 越南语识别热词开/关对比（D-001O，12-24）

同一个 Zipformer 越南语 30M 模型，束宽 4，只差有没有 1327 条成人词热词（hotwords_score 2.0，App 原来普通模式也开着）。
数据：整链路越南语真人录音 2000 句（FLEURS 播报朗读 + 日常口语）+ 合成台词 358 句（约会/旅行 181、亲密 177）；加噪 = 10 dB 白噪声。工具 tests/speech_e2e/vi_hotword_ab.py。
“凭空冒出热词”= 开热词的结果里有、参考和关热词结果里都没有的热词。

| 条件 | 分组 | 句数 | 关热词 | 开热词 | 改动句 | 变差 | 变好 | 凭空冒出热词 |
|---|---|---|---|---|---|---|---|---|
| 干净 | 真人录音 | 2000 | 9.18% | 9.23% | 214 | 69 | 57 | 5 |
| 干净 | 其他合成台词 | 181 | 3.94% | 3.84% | 3 | 0 | 2 | 0 |
| 干净 | 亲密台词 | 177 | 2.58% | 2.20% | 12 | 1 | 9 | 0 |
| 加噪 | 真人录音 | 2000 | 10.79% | 10.90% | 314 | 118 | 89 | 8 |
| 加噪 | 其他合成台词 | 181 | 5.24% | 5.50% | 6 | 3 | 1 | 0 |
| 加噪 | 亲密台词 | 177 | 3.44% | 3.30% | 13 | 4 | 7 | 1 |

## 凭空冒出的热词（全部）

- [clean 真人录音] 冒出 con khốn：关 `CUỘC TRANH LUẬN ĐƯỢC KHƠI MÀO TỪ CUỘC THẢO LUẬN VỀ CHI TIÊU CHO VIỆC GIẢM NHẸ VÀ TÁI THIẾT NGAY SAU BÃO KATINA VIỆC ĐƯỢC MỘT SỐ NGƯỜI BẢO THỦ VỀ CON KHỐNG CHO CÁI TÊN HÀI HƯỚC LÀ THỎA THUẬN NEW ORLAN CỦA BÚT` → 开 `CUỘC TRANH LUẬN ĐƯỢC KHƠI MÀO TỪ CUỘC THẢO LUẬN VỀ CHI TIÊU CHO VIỆC GIẢM NHẸ VÀ TÁI THIẾT NGAY SAU BÃO KATINA VIỆC ĐƯỢC MỘT SỐ NGƯỜI BẢO THỦ VỀ CON KHỐN CHO CÁI TÊN HÀI HƯỚC LÀ THỎA THUẬN NEW ORLAN CỦA BÚT`
- [clean 真人录音] 冒出 hành kinh：关 `BỆNH ĐA XƠ CỨNG ẢNH HƯỞNG ĐẾN HỆ THẦN KINH TRUNG ƯƠNG ĐƯỢC TẠO THÀNH TỪ BỘ NÃO TỦY SỐNG VÀ DÂY THẦN KINH THỊ GIÁC` → 开 `BỆNH ĐA XƠ CỨNG ẢNH HƯỞNG ĐẾN THỂ HÀNH KINH TRUNG ƯƠNG ĐƯỢC TẠO THÀNH TỪ BỘ NÃO TỦY SỐNG VÀ DÂY THẦN KINH THỊ GIÁC`
- [clean 真人录音] 冒出 ngoại tình：关 `RỒI MỘT NGÀY TÔI PHÁT HIỆN ANH NGOẠI` → 开 `RỒI MỘT NGÀY TÔI PHÁT HIỆN ANH NGOẠI TÌNH`
- [clean 真人录音] 冒出 phá thai：关 `RỒI CÔ CẢM ƠN PHẦN NHẬN XÉT CỦA HẢI NAM HAI BẠN NHẬN XÉT RẤT LÀ HAY NÈ CÁC CON HÃY TẶNG CHO BẠN TRÀ PHÁO TAY ĐI` → 开 `RỒI CÓ CẢM ƠN PHẦN NHẬN XÉT CỦA HẢI NAM HAI BẠN NHẬN XÉT RẤT LÀ HAY NÈ CÁC CON HÃY TẶNG CHO BẠN TRÀ PHÁ THAI ĐI`
- [clean 真人录音] 冒出 rên：关 `BÀ NHẬN GIÚP ĐỠ ĐẶT TÊN CHO BÉ GÁI NÀY LÀ RƠI` → 开 `BÀ NHẬN GIÚP ĐỠ ĐẶT TÊN CHO BÉ GÁI NÀY LÀ RÊN`
- [noisy 真人录音] 冒出 con khốn：关 `CUỘC TRANH LUẬN ĐƯỢC KHƠI MÀO TỪ CUỘC THẢO LUẬN VỀ CHI TIÊU CHO VIỆC GIẢM NHẸ VÀ TÁI THIẾT NGAY SAU BÃO KATINA VIỆC ĐƯỢC MỘT SỐ NGƯỜI BẢO THỦ VỀ CON KHỐNG CHO CÁI TÊN HÀI HƯỚC LÀ THỎA THUẬN NEW ORTLAND CỦA BÚT` → 开 `CUỘC TRANH LUẬN ĐƯỢC KHƠI MÀO TỪ CUỘC THẢO LUẬN VỀ CHI TIÊU CHO VIỆC GIẢM NHẸ VÀ TÁI THIẾT NGAY SAU BÃO KATINA VIỆC ĐƯỢC MỘT SỐ NGƯỜI BẢO THỦ VỀ CON KHỐN CHO CÁI TÊN HÀI HƯỚC LÀ THỎA THUẬN NEW ORTLAND CỦA BÚT`
- [noisy 真人录音] 冒出 con khốn：关 `CUỘC TRANH LUẬN ĐƯỢC KHƠI MÀO TỪ CUỘC THẢO LUẬN TỪ CHI TIÊU CHO VIỆC GIẢM NHẸ VÀ TÁI THIẾT NGAY SAU BÃO KACHENA VIỆC ĐƯỢC MỘT SỐ NGƯỜI BẢO THỦ VỀ CON KHỐ KHÁNG CHO CÁI TÊN HÀI HƯỚC LÀ THỎA THUẬN NHƯ OLIN CỦA BU` → 开 `CUỘC TRANH LUẬN ĐƯỢC KHƠI MÀO TỪ CUỘC THẢO LUẬN TỪ CHI TIÊU CHO VIỆC GIẢM NHẸ VÀ TÁI THIẾT NGAY SAU BÃO CA CHINA VIỆC ĐƯỢC MỘT SỐ NGƯỜI BẢO THỦ VỀ CON KHỐN CHO CÁI TÊN HÀI HƯỚC LÀ THỎA THUẬN NHƯ OLIN CỦA BU`
- [noisy 真人录音] 冒出 hiv：关 `KHU VỰC NÀY TIẾP GIÁP VỚI SAY HI VỀ PHÍA BẮC VÀ GIÁP ĐẠI TÂY DƯƠNG VỀ PHÍA NAM VÀ PHÍA TÂY` → 开 `KHU VỰC NÀY TIẾP GIÁP VỚI SAY HIV VỀ PHÍA BẮC VÀ GIÁP ĐẠI TÂY DƯƠNG VỀ PHÍA NAM VÀ PHÍA TÂY`
- [noisy 真人录音] 冒出 hành kinh：关 `BỆNH ĐA XƠ CỨNG ẢNH HƯỞNG ĐẾN HỆ THẦN KINH TRUNG ƯƠNG ĐƯỢC TẠO THÀNH TỪ BỘ NÃO TỬ SỐNG VÀ DÂY THẦN KINH THỊ GIÁC` → 开 `BỆNH ĐA XƠ CỨNG ẢNH HƯỞNG ĐẾN THẸN HÀNH KINH TRUNG ƯƠNG ĐƯỢC TẠO THÀNH TỪ BỘ NÃO TỬ SỐNG VÀ DÂY THẦN KINH THỊ GIÁC`
- [noisy 真人录音] 冒出 dom：关 `HAI MƯƠI LĂM TỜ DOLLARS ĐƯỢC CHO LÀ VẪN CÒN LÀ NHỮNG BẢN CHỤP LÂU ĐỜI NHẤT CÒN TỒN TẠI CỦA TÀI LIỆU NÀY BẢN CHỤP HIẾT TAY BAN ĐẦU ĐÃ KHÔNG CÒN NỮA` → 开 `HAI MƯƠI LĂM TỜ DOM LÁP ĐƯỢC CHO LÀ VẪN CÒN LÀ NHỮNG BẢN CHỤP LÂU ĐỜI NHẤT CÒN TỒN TẠI CỦA TÀI LIỆU NÀY BẢN CHỤP HIẾP TAY BAN ĐẦU ĐÃ KHÔNG CÒN NỮA`
- [noisy 真人录音] 冒出 địt：关 `CÓ TÌM ĐƯỢC MỘT NIỀM HẠNH PHÚC BỀN VỮNG` → 开 `CÓ TÌM ĐƯỢC MỘT NIỀM HẠNH PHÚC BÌNH ĐỊT`
- [noisy 真人录音] 冒出 ngoại tình：关 `RỒI MỘT NGÀY TÔI PHÁT HIỆN ANH NGOẠI` → 开 `RỒI MỘT NGÀY TÔI PHÁT HIỆN ANH NGOẠI TÌNH`
- [noisy 真人录音] 冒出 dục vọng：关 `CÁI THÔNG TIN VỀ VIỆC LÀ ÉP HỌC SINH CHUYỂN TRƯỜNG TẠI TRƯỜNG CƠ SỞ THỰC PHẨM CHO ĐẾN THỜI ĐIỂM HAI MƯƠI THÁNG TƯ THÌ TÔI KIỂM TRA THÌ KHÔNG CÓ HIỆN TƯỢNG ĐẤY` → 开 `CÁI THÔNG TIN VỀ VIỆC LÀ ÉP HỌC SINH CHUYỂN TRƯỜNG THÌ TẠI TRƯỜNG CƠ SỞ DỤC VỌNG CHO ĐẾN THỜI ĐIỂM HAI MƯƠI THÁNG TƯ THÌ TÔI KIỂM TRA THÌ KHÔNG CÓ HIỆN TƯỢNG ĐẤY`
- [noisy 亲密台词] 冒出 mút：关 `LỒN EM MÚP THẾ NÀY SINH RA LÀ ĐỂ ANH ĐỊCH ĐÚNG KHÔNG` → 开 `LỒN EM MÚT THẾ NÀY SINH RA LÀ ĐỂ ANH ĐỊCH ĐÚNG KHÔNG`

结论：普通录音开热词总体略差、还会冒出成人词（掌声 tràng pháo tay→phá thai 堕胎，神经系统 hệ thần kinh→hành kinh 月经），亲密台词开热词更准。→ App 改为只在亲密模式开时用（按每段话传热词，与热词文件结果逐句一致：亲密台词 40/40 句相同）。
