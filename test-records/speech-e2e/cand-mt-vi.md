## vi：识别结果翻成中文（Hy-MT3-1.8B，与 App 同提示词；COMET 参考 = FLEURS 人工译文）

正确原文翻译（上限）：COMET **86.86**（200 句有人工参考）。带 |silver 的栏 = 口语对话录音，没有人工译文，参考用“正确原文的译文”（量识别错误把翻译带偏多少，满分附近≈没带偏）

| 候选 | clean COMET（chrF） | phone COMET（chrF） | noisy COMET（chrF） | 句数 |
|---|---|---|---|---|
| cohere2 | 83.3（24.5） | 80.0（23.0） | 73.6（20.1） | 193 |
| vi30 | 81.1（22.2） | 73.6（18.7） | 63.2（15.1） | 200 |

<details><summary>示例（干净录音前 4 句）</summary>

- 原文：Tại nhiều thành phố khác ở Ý và khu vực khác trên thế giới, đặc biệt là tại Ba Lan, những hệ thống tương tự cũng được lắp đặt và được theo dõi qua màn；人工中文：在意大利很多其他城市以及世界上其他地方，尤其是波兰，都设置了类似的设施，以供大量群众观看。；原文译：在意大利的许多其他城市以及世界其他地区，尤其是波兰，类似的系统也已安装，并由众多观众通过屏幕进行监控。
  - cohere2：Tại nhiều thành phố khác ở Ý và khu vực khác trên thế giới, đặc biệt là tại Ba Lan, Những hệ thống t → 在意大利的许多其他城市以及世界其他地区，尤其是波兰，类似的系统也已安装，并由众多观众通过屏幕进行监控。（86）
  - vi30：Tại nhiều thành phố khác ở Ý và khu vực khác trên thế giới, đặc biệt là tại Ba Lan, Những hệ thống t → 在意大利的许多其他城市以及世界其他地区，尤其是波兰，类似的系统也已安装，并由众多观众通过屏幕进行监控。（86）
- 原文：Một số chuyến du lịch sẽ đề cập đến thành phố Berlin, Đức trong tờ quảng cáo. Như bạn thấy trên bản đồ, Berlin không nằm gần biển và chuyến tham quan ；人工中文：有些邮轮在宣传手册上以德国柏林为亮点。正如从上面地图中看到的那样，柏林并没有靠近大海的地方，而且游船价格并不包括游览这座城市的费用。；原文译：部分旅行行程会在宣传册中提到德国柏林这座城市。如你在地图上所见，柏林并不靠近海边，游览这座城市的内容不会包含在旅行价格中。
  - cohere2：Một số chuyến du lịch sẽ đề cập đến Thành phố Berlin, Đức trong tờ quảng cáo, Như bạn thấy trên bản  → 部分旅行行程会在宣传册中提及德国柏林市。如你在地图上所见，柏林并不靠近海边，游览这座城市的内容不会包含在行程价格内。（86）
  - vi30：Một số chuyến du lịch sẽ đề cập đến thành phố Berlin đứng trong tầng quảng cáo, Như bạn thấy trên bả → 部分旅行行程会在广告牌上提及柏林这座城市；如你在地图上所见，柏林并不靠近海边，游览这座城市的行程不会包含在旅行价格中。（84）
- 原文：Công viên quốc gia Plitvice Lakes có khu rừng rậm rạp, chủ yếu là cây sồi, cây vân sam và cây linh sam và cùng với sự pha trộn thảm thực vật của vùng ；人工中文：普利特维茨湖国家公园森林茂密，主要树种有山毛榉、云杉和冷杉，并以高山和地中海植被混合为特色。；原文译：普利特维采湖国家公园内有茂密的森林，主要由橡树、云杉和冷杉构成，并带有阿尔卑斯地区和地中海地区的植物群落混合。
  - cohere2：Công viên quốc gia East Palace, Có khu rừng rậm rạp, Chủ yếu là cây sồi cây vân sam và cây linh sam  → 东宫国家公园，内有茂密的森林，主要由橡树、胡桃树和榛子树组成，并伴随有地中海与安纳托利亚地区的植物群落混合。（83）
  - vi30：Công viên quốc gia EXP Vaillac, Có khu rừng rậm rạp, Chủ yếu là cây sồi, cây vân sam và cây linh sam → 瓦利亚克EXP国家公园，拥有茂密的森林，主要由橡树、冬青树和榛子树构成，并带有地中海地区的植物群落混合。（84）
- 原文：Một trong những phương pháp phổ biến nhất được sử dụng để minh họa tầm quan trọng của xã hội hóa là dẫn chứng một vài trường hợp đáng tiếc về trẻ em l；人工中文：要说明社会化的重要性，最常用的方法之一是利用少数不幸儿童的案例。这些儿童由于被忽视、遭遇不幸或遭到故意虐待，在成长过程中没有在成年人的帮助下实现社会化。；原文译：用于说明社会化重要性的最常用方法之一，就是列举一些令人遗憾的儿童案例，涉及在儿童成年后因养育者疏于照料、遭遇不幸，或故意虐待、缺乏社会接触而出现的情形。
  - cohere2：Một trong những phương pháp phổ biến nhất được sử dụng để minh họa tầm quan trọng của xã hội hóa là  → 用于说明社会化重要性的最常用方法之一，就是列举一些关于儿童的令人遗憾的案例，这些案例涉及不幸的忽视或故意的、来自抚养者的社会接触缺失，当儿童……（78）
  - vi30：Một trong những phương pháp phổ biến nhất được sử dụng để minh họa tầm quan trọng của xã hội hóa là  → 用于说明社会化重要性的最常用方法之一，就是列举一些关于儿童的令人遗憾的案例，涉及不幸被忽视或蓄意虐待的情况；当儿童成年后，来自抚养者的社会接触便随之到来。（81）

</details>

