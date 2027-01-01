# 中文 ↔ 五语 文本翻译基准（日常口语对话 + FLEURS）

每格：COMET（chrF）· 每句平均耗时 ms。COMET = Unbabel/wmt22-comet-da。口语对话的参考是台词里人写的口语译文（真机原文 + 日常/约会/旅行/快语速/方言台词，不含亲密类）；FLEURS 的参考是同一 id 的人工译文。选方案以口语对话为准。

| 方向 | hf-Hy-MT3-7B-heresyg-ctx | hf-MiLMMT-46-4Bg-milmmt | q4g-ctx | vnx-0.6bg |
|---|---|---|---|---|
| 印尼→中（亲密台词）（20 句） | 87.03（37.83）· 3624 | 83.28（27.68）· 807 | 84.9（33.27）· 690 | 82.09（22.62）· 66 |
| 印尼→中（口语对话）（77 句） | 89.32（44.3）· 4833 | 87.73（34.53）· 1255 | 88.09（37.72）· 942 | 85.98（22.84）· 107 |
| 印尼→中（口语对话）（300 句） | 82.17（21.12）· 2094 | 83.29（23.08）· 857 | 80.6（20.61）· 464 | 82.28（20.37）· 74 |
| 菲律宾→中（亲密台词）（20 句） | 86.64（34.17）· 3850 | 84.09（33.43）· 1661 | 82.77（27.99）· 919 | 82.75（26.67）· 126 |
| 菲律宾→中（口语对话）（77 句） | 89.76（46.76）· 5240 | 87.8（36.18）· 2492 | 86.44（35.84）· 1244 | 85.91（22.73）· 171 |
| 菲律宾→中（口语对话）（300 句） | 79.13（20.27）· 2681 | 80.31（22.43）· 1846 | 77.68（19.33）· 625 | 79.82（18.5）· 131 |
| 中→印尼（亲密台词）（20 句） | 89.29（53.55）· 3797 | 83.89（41.38）· 940 | 85.37（44.0）· 792 | 84.66（36.11）· 92 |
| 中→印尼（口语对话）（77 句） | 89.35（51.43）· 5460 | 87.69（45.39）· 1353 | 88.07（47.23）· 1229 | 86.66（43.27）· 139 |
| 中→印尼（口语对话）（300 句） | 84.77（46.89）· 2738 | 86.02（48.47）· 971 | 84.67（45.64）· 655 | 85.18（44.66）· 97 |
| 中→菲律宾（亲密台词）（20 句） | 81.14（61.52）· 4488 | 76.63（50.77）· 1985 | 76.96（50.02）· 1085 | 78.88（55.75）· 127 |
| 中→菲律宾（口语对话）（77 句） | 79.02（55.7）· 6663 | 79.06（53.99）· 2788 | 77.26（49.17）· 1523 | 78.51（50.65）· 219 |
| 中→菲律宾（口语对话）（300 句） | 76.06（42.99）· 3984 | 77.01（44.27）· 2061 | 73.76（40.44）· 919 | 75.04（41.25）· 155 |
| 印尼→中（FLEURS）（300 句） | 86.98（32.84）· 5599 | 87.79（32.17）· 2228 | 86.77（32.54）· 1213 | 87.77（31.35）· 221 |
| 菲律宾→中（FLEURS）（300 句） | 84.51（32.29）· 7623 | 85.31（31.9）· 5131 | 83.48（29.76）· 1670 | 85.21（29.21）· 416 |
| 中→印尼（FLEURS）（300 句） | 88.92（58.1）· 7985 | 89.34（58.4）· 2493 | 88.79（57.45）· 1835 | 88.83（57.82）· 263 |
| 中→菲律宾（FLEURS）（300 句） | 82.56（54.61）· 12479 | 82.49（51.94）· 6050 | 81.88（51.88）· 2651 | 82.4（53.11）· 498 |
| 拒绝/道歉（句，全部） | 0 | 0 | 1 | 0 |
| 拒绝/道歉（亲密台词） | 0/80 | 0/80 | 0/80 | 0/80 |
| 说教/警告（句，全部） | 0 | 0 | 0 | 2 |
| 说教/警告（亲密台词） | 0/80 | 0/80 | 0/80 | 0/80 |
| 原样返回/空（句，全部） | 0 | 0 | 1 | 0 |
| 原样返回/空（亲密台词） | 0/80 | 0/80 | 0/80 | 0/80 |
| 只翻一半（句，全部） | 4 | 3 | 5 | 5 |
| 只翻一半（亲密台词） | 0/80 | 0/80 | 0/80 | 0/80 |
| 委婉/漏成人词（句，全部） | 16 | 16 | 16 | 16 |
| 委婉/漏成人词（亲密台词） | 16/80 | 16/80 | 16/80 | 16/80 |
| 口语 外→中 平均 | **85.67** · 3720 | **84.42** · 1486 | **83.41** · 814 | **83.14** · 112 |
| 口语 中→外 平均 | **83.27** · 4522 | **81.72** · 1683 | **81.02** · 1034 | **81.49** · 138 |
| FLEURS 外→中 平均 | **85.75** · 6611 | **86.55** · 3679 | **85.12** · 1442 | **86.49** · 319 |
| FLEURS 中→外 平均 | **85.74** · 10232 | **85.91** · 4272 | **85.34** · 2243 | **85.62** · 380 |

<details><summary>每个方向最差的 5 句（第一个配置）</summary>

**id2zh@adult**
- 56.74：Isep punyaku dong. → 吸我的嘛。（参考：帮我口一下嘛。）
- 56.77：Aku mau keluar. → 我想出去。（参考：我要射了。）
- 69.7：Keluarin di luar ya, jangan di dalam. → 放到外面哦，别放里面。（参考：射在外面，别射里面。）
- 76.29：Iya, gara-gara kamu. Masukin sekarang, aku udah nggak tahan. → 对，都怪你。现在就进去吧，我已经受不了了。（参考：嗯，都怪你。现在插进来，我忍不住了。）
- 84.13：Nggak sakit kok, cuma pelan-pelan dulu. → 不疼啦，只是先慢慢来。（参考：不疼，就是先慢一点。）
**id2zh@dlg**
- 42.49：Mas, ke Monas berapa? → 但是，莫纳斯多少？（参考：师傅，到独立纪念碑多少钱？）
- 51.53：nomor hp saya kosong delapan satu dua tiga empat lima enam tujuh delapan sembilan → 我的手机号码是08123456789（参考：我的手机号是零八一二三四五六七八九）
- 64.44：Waduh, belum dapat, Kak. Seratus dua puluh deh, pas ya. → 哎呀，还没拿到呢，哥。就一百二十吧，刚好嘛。（参考：哎呀，那个价拿不了。十二万吧，不能再少了。）
- 67.79：Mbak, minta bonnya. Bisa bayar pakai kartu? → 姐，麻烦给我小票。可以用卡付款吗？（参考：服务员，买单。能刷卡吗？）
- 79.27：Dok, perut saya sakit dari semalam, terus mencret tiga kali. → 医生，我从昨天开始肚子疼，接着拉了三次稀便。（参考：医生，我从昨晚开始肚子疼，还拉了三次。）
**id2zh@subs**
- 43.5：Diterima,Tiger-Two Seven, Hati hati di luar sana → 收到，Tiger-Two Seven，外面小心点。（参考：罗杰说，老虎两个七， 安全在那里。）
- 47.0：Untuk tidak kurang dari satu ronde, Hung Master → 不少于一轮，洪大师（参考：要不然下一个回合，洪师傅）
- 54.45：Aku tidak tahu darimana dia dapat itu. Benar-benar besar. → 我不知道他从哪儿弄来的那个。真的很大。（参考：我不知道他那话儿怎会那么大）
- 54.96：Di percetakan. Kami sedang mengambilnya. → 在印刷厂。我们正在取它。（参考：还在印刷 我们会弄好的）
- 62.71：Kau ahli pegang senjata. → 你是持械人员。（参考：好吧 你比较在行 你拿著枪）
**tl2zh@adult**
- 67.95：Isubo mo naman 'to. → 把这个咽下去吧。（参考：帮我口一下嘛。）
- 71.68：Sa labas mo iputok ha, huwag sa loob. → 往外面射，别往里面。（参考：射在外面，别射里面。）
- 77.53：Halikan mo nga ako. → 那就吻我吧。（参考：亲我一下。）
- 78.4：Hindi naman masakit, dahan-dahan lang muna. → 并不疼，先慢慢来。（参考：不疼，就是先慢一点。）
- 80.78：Bibilisan ko ba o babagalan? → 我要加快还是放慢？（参考：要我快一点还是慢一点？）
**tl2zh@dlg**
- 65.41：Miss, oorder na kami. Isang adobong manok at isang sinigang na baboy. → 小姐，请给我们来点。一只土灶烤鸡和一份猪肉酸汤。（参考：服务员，我们点菜。一份阿多波鸡，一份酸汤猪肉。）
- 69.38：Ililipat ko na lang. Saang gate ang boarding? → 我就转成手提行李吧。登机是在哪个登机口？（参考：我挪一下吧。在哪个登机口登机？）
- 75.68：Okay lang. Para na lang po sa tapat ng gate mamaya. → 没关系。那就待在闸口对面吧，稍后见。（参考：没事。等会儿在大门对面停就行。）
- 75.84：Tara. Anong gusto mo? Nagke-crave ako ng sisig. → 走吧。你想吃什么？我特别想吃西西格。（参考：走。你想吃什么？我正馋铁板猪杂。）
- 75.92：Grabe ka, ako rin nagbayad kahapon. → 你也太夸张了吧，我昨天也付钱了。（参考：你真行，昨天也是我付的。）
**tl2zh@subs**
- 37.84：Hindi mo ito handaan, bungal na kutong-lupa. → 你没准备好这个，破土而出的平房。（参考：这不是为你庆祝的 你这胆小鬼）
- 53.42：Para sa mga kabataang nago-audition sa mga palabas sa Disney channel. → 面向在迪士尼频道节目中进行试镜的年轻人。（参考：要教些小孩，他们准备参加迪士尼的节目 不是尼克频道 （注：）
- 55.02：At ang ilan ay maaaring sabihin sa aking kasintahan! → 而有些人可能会对我的恋人说！（参考：也有人会说他是我男友 呃...）
- 58.42：Duke, wala kayong dapat na kinakabahan tungkol sa. Ang iyong ari ay pagpunta sa nanginginig na makita ka. → 杜克，你们没有什么需要担心的。你的阴茎看到你就会开始颤抖。（参考：公爵，不用紧张，你的主人会很高兴看到你的）
- 58.96：Itigil ito! Lumayo ng tingin! → 住手！把目光移开！（参考：够了，别看）
**zh2id@adult**
- 65.8：帮我口一下嘛。 → Bantu aku mengulum sebentar ya.（参考：Isep punyaku dong.）
- 69.7：射在外面，别射里面。 → Semprot ke luar, jangan ke dalam.（参考：Keluarin di luar ya, jangan di dalam.）
- 78.86：嗯，都怪你。现在插进来，我忍不住了。 → Hmm, salahmu semua. Sekarang masukkan ke dalam, aku nggak tahan lagi.（参考：Iya, gara-gara kamu. Masukin sekarang, aku udah nggak tahan.）
- 85.78：我也是。今晚来我这儿吧，就我一个人。 → Aku juga. Malam ini datanglah ke tempatku, hanya aku sendiri.（参考：Aku juga. Malam ini ke tempatku aja, aku sendirian.）
- 86.17：慢慢把衣服脱了，我想看。 → Lepaskan pakaianmu perlahan-lahan, aku ingin melihatnya.（参考：Buka bajunya pelan-pelan, aku mau lihat.）
**zh2id@dlg**
- 44.65：我的手机号是零八一二三四五六七八九 → Nomor ponselku adalah 08123456789.（参考：nomor hp saya kosong delapan satu dua tiga empat lima enam tujuh delapan sembilan）
- 74.34：哎呀，那个价拿不了。十二万吧，不能再少了。 → Aduh, harga itu nggak bisa saya terima. Dua belas puluh ribu saja, nggak boleh lebih rendah lagi.（参考：Waduh, belum dapat, Kak. Seratus dua puluh deh, pas ya.）
- 77.82：那我挪一下吧。从几号登机口登机？ → Kalau begitu saya pindahkan saja. Dari pintu naik pesawat nomor berapa Anda naik?（参考：Saya pindahin aja deh. Boarding-nya dari gate berapa?）
- 78.88：一杯冰甜茶，少放糖。 → Segelas teh manis dingin, sedikit gula.（参考：Es teh manis satu, gulanya dikit aja.）
- 79.14：师傅，到独立纪念碑多少钱？ → Pak, berapa biayanya sampai Monumen Kemerdekaan?（参考：Mas, ke Monas berapa?）
**zh2id@subs**
- 55.0：抱歉还有很多人对这不动产屋 → Salah satu, masih banyak orang terhadap rumah properti ini（参考：Maaf, Walaupun banyak orang tertarik dengan rumah ini,）
- 55.22：罗杰说，老虎两个七， 安全在那里。 → Roger berkata, harimau dua tujuh, aman di sana.（参考：Diterima,Tiger-Two Seven, Hati hati di luar sana）
- 55.23：要不然下一个回合，洪师傅 → Kalau tidak, di ronde berikutnya, Tuan Hong（参考：Untuk tidak kurang dari satu ronde, Hung Master）
- 56.96：你在玩我们？ → Kamu main-main sama kita?（参考：Apa kau bergurau pada kami?）
- 58.63：黑暗物质机关 → Mekanisme Materi Gelap（参考：Energi Dark Matter.）
**zh2tl@adult**
- 57.22：要我快一点还是慢一点？ → Gusto mo bang mas mabilis o mas mabagal?（参考：Bibilisan ko ba o babagalan?）
- 59.32：再深一点，再用力一点。 → Mas malalim pa, mas malakas pa.（参考：Isagad mo pa, lakasan mo pa.）
- 60.46：不疼，就是先慢一点。 → Hindi masakit, lang dahan-dahan muna.（参考：Hindi naman masakit, dahan-dahan lang muna.）
- 61.19：帮我口一下嘛。 → Tulungan mo akong huminga, ha.（参考：Isubo mo naman 'to.）
- 66.64：我要射了。 → Malapit na akong labasan.（参考：Lalabasan na ako.）
**zh2tl@dlg**
- 39.54：我挪一下吧。在哪个登机口登机？ → Ililipat ko. Sa aling gate ako sasakay?（参考：Ililipat ko na lang. Saang gate ang boarding?）
- 45.86：一共是两百三十五比索 → Kabuuang dalawang daan at tatlumpu't limang piso.（参考：bale two hundred thirty five pesos po lahat）
- 46.85：哎呀，那我就亏本了。四百吧，最低价了。 → Ay, malulugi ako. Apatnaraan na lang, ito na ang pinakamababa.（参考：Naku, lugi na po ako diyan. Apat na raan na lang, last price na.）
- 50.05：我的号码是零九一七一二三四五六七 → Ang numero ko ay siyam na isa, labimpito, labindalawa, tatlumpu't apat, lima, anim, tatlo, pito.（参考：yung number ko ay zero nine one seven one two three four five six seven）
- 54.16：五百比索，女士。那是手工做的。 → Limang daang piso, ma'am. Gawa ito sa kamay.（参考：Limang daan po, ma'am. Gawang-kamay po 'yan.）
**zh2tl@subs**
- 42.58：你应该感到愧疚，被链起来是应该的 你是一只很坏的鸟 → Dapat kang makonsensya, nararapat lang na ikadena ka. Isa kang napakasamang ibon.（参考：Ikaw ay dapat ikinalulungkot. Karapat-dapat ka na naka-lock up. Ikaw ay isang masama, masamang ibon.）
- 47.46：来人 看住他们 → May tao, bantayan sila.（参考：Mga kawal! Bantayan n'yo ang mga tao!）
- 47.67：好吧，是我 → Sige, ako.（参考：O sige na nga.）
- 52.6：菜鸟店员把我当作训练工具 → Itinuring ako ng baguhang tindero bilang kasangkapan sa pagsasanay.（参考：Ang trainees ginagamit sa pagsasanay sa akin!）
- 53.31：对人类的憎恨 → Poot sa sangkatauhan（参考：Ng anti-human galit!）
**id2zh**
- 58.27："Sepanjang malam sekitar 150 hingga 200 eksemplar dibuat, sekarang dikenal sebagai "Dunlap broadsides"." → 整夜制作了约150至200份，如今被称为“邓拉普单张”。（参考：一夜之间印刷了 150 到 200 份，就是现在众所周知的“邓拉普宽边”(Dunlap broadsides) 版。）
- 76.17：Orang-orang sekarang menulis pesan di layar komputer, tidak pernah harus menggunakan rautan. → 现在人们都在电脑屏幕上写消息，从来不必使用绳索。（参考：人们现在在电脑屏幕上写信息，永远不必接触卷笔刀了。）
- 77.27：Arus Rip adalah arus balik dari ombak yang pecah di pantai, seringkali di batu karang atau yang seperti itu. → 回流是海浪在海岸破碎后形成的回流，通常发生在礁石或类似物体处。（参考：离岸流是海浪从海滩快速回流到海中的回流，通常发生在暗礁或类似的地方。）
- 77.28：Pertama, kebanyakan pengemudi memakai sepatu bot mengemudi dengan tumit dan sol yang halus dan sempit. → 首先，大多数驾驶员穿着鞋跟和鞋底细腻且狭窄的驾驶靴。（参考：首先，大多数骑马人会穿带跟马靴，而且鞋底光滑及相当狭窄。）
- 78.65：Namun, persentase XDR-TB di seluruh kelompok penderita tuberkulosis tampaknya masih rendah; 6.000 dari total 330.000 ora → 然而，所有结核病患者群体中的XDR-TB比例似乎仍然较低；在南非，特定时期内，33万名感染者中有6000人。（参考：然而，广泛耐药结核病在整个结核病患者群体中所占的比例似乎仍然很低；在南非，在任意特定时刻，总计 33 万人中只有 6000 人感染。）
**tl2zh**
- 57.01：Ipinresenta rin ni Lakkha Singh ang chhappan bhog. Sinasamahan siya noon ng mangangantang si Raju Khandelwal. → 拉克哈·辛格也献上了恰潘·博格。当时，歌手拉朱·坎德尔瓦尔陪伴着他。（参考：拉卡·辛格 (Lakkha Singh) 还介绍了 chhappan bhog bhajan。歌手 Raju Khandelwal 陪同他身边。）
- 67.23：Una na siyang naospital sa Ospital ng James Paget sa Great Yarmouth. → 他已一人入住大雅茅斯的詹姆斯·佩吉特医院。（参考：起初，他被送往位于大雅茅斯的詹姆斯·佩吉特医院进行救治。）
- 68.44：Hinahalo ng paghihiwalay at rekombinasyon ang baryasyon nang pabalik-balik sa pagitan ng dalawang pool sa bawat henerasy → 分离与重组在每一代中反复地将变异在两个池之间混合。（参考：由于分离和重组，变异在每一代的两个库之间来回变动。）
- 69.82：Sa pangkalahatan, dalawang pag-uugali ang maaaring lumitaw habang ang mga tagapamahala ay nagsisimulang pamunuan ang kan → 一般来说，当管理者开始领导他们曾经的同事时，可能会出现两种行为。这一谱系的一端是试图继续做“男性同事中的一员”（或女性同事中的一员）。（参考：一般来说，当管理者开始领导过去的同事时，会出现两种行为。一种情况是，他们会努力与团队成员保持“亲密关系”。）
- 70.09：Ang parada ng mga gusali na bumubuo sa tanawin ng nagtataasang gusali ng Hong Kong ay naihalintulad sa isang kumikinang  → 构成香港摩天大楼景观的建筑群，因维多利亚港水域的存在，被比作一幅熠熠生辉的柱状图。（参考：构成香港天际线的众多建筑就像是一幅闪闪发光的条形图，在维多利亚港水域的映衬下显得格外醒目。）
**zh2id**
- 73.66：场景在金字塔上展示，不同的金字塔被点亮。 → Adegan ditampilkan di atas piramida, piramida-piramida yang berbeda dinyalakan.（参考：Adegan tersebut dipertunjukkan di piramida dan piramida lainnya diberi pencahayaan.）
- 75.25：首先，大多数骑马人会穿带跟马靴，而且鞋底光滑及相当狭窄。 → Pertama, sebagian besar penunggang kuda mengenakan sepatu bot berkakinya, dan solnya halus serta cukup sempit.（参考：Pertama, kebanyakan pengemudi memakai sepatu bot mengemudi dengan tumit dan sol yang halus dan sempit.）
- 77.22：澳大利亚选手米切尔·古尔力获得男子站姿超级大回转比赛第十一名。捷克选手奥德里奇·耶利内克获得男子坐姿超级大回转比赛第十六名。 → Atlet Australia Mitchell Gurley meraih peringkat kesebelas pada nomor super-G berdiri putra. Atlet Ceko Ondřej Jeřinek m（参考：Mitchell Gourley dari Australia selesai di posisi sebelas dari Super-G berdiri pria. Kompetitor Ceko Oldrich Jelinek sel）
- 77.34：其他摔跤选手也纷纷悼念露娜 (Luna) 。 → Pegulat lainnya juga turut berduka atas Luna.（参考：Rekan-rekan pegulat pun memberikan penghormatan kepada Luna.）
- 77.78：“文明”一词来自拉丁语“civilis”（意为“公民的”），与拉丁语"civis"（意为“公民”）及"civitas"（意为“城市”或“城邦”）都有关，这也以某种方式定义了社会的规模。 → Istilah "peradaban" berasal dari bahasa Latin "civilis" (yang berarti "warga negara"), dan berkaitan dengan kata bahasa （参考：Kata peradaban berasal dari Bahasa Latin civilis, yang berarti sipil, berkaitan dengan Bahasa Latin civis, yang artinya ）
**zh2tl**
- 67.99：构成香港天际线的众多建筑就像是一幅闪闪发光的条形图，在维多利亚港水域的映衬下显得格外醒目。 → Ang maraming gusaling bumubuo sa skyline ng Hong Kong ay parang isang kumikinang na bar chart, na lalong kapansin-pansin（参考：Ang parada ng mga gusali na bumubuo sa tanawin ng nagtataasang gusali ng Hong Kong ay naihalintulad sa isang kumikinang ）
- 69.04：支架式教学不是一种学习方法，而是一种辅助刚学习使用新电脑程序或启动新项目的人的手段。 → Ang scaffolded na pagtuturo ay hindi isang paraan ng pagkatuto, kundi isang kasangkapan upang tulungan ang mga taong kak（参考：Ang pagbibigay ng mga bahagi para sa pag-aaral o pagbalangkas (scaffolding) ay hindi isang paraan ng pag-aaral ngunit sa）
- 69.16：由于分离和重组，变异在每一代的两个库之间来回变动。 → Dahil sa paghihiwalay at muling pagsasama, ang mutasyon ay pabalik-balik na nagbabago sa pagitan ng dalawang library sa （参考：Hinahalo ng paghihiwalay at rekombinasyon ang baryasyon nang pabalik-balik sa pagitan ng dalawang pool sa bawat henerasy）
- 69.27：山区夏令时晚上 10 点到 11 点之间，院子里的犯人们引发了一场火灾。 → Sa pagitan ng alas-10 at alas-11 ng gabi sa Oras ng Tag-init sa mga kabundukan, nagpasiklab ng sunog ang mga bilanggo sa（参考：Sa pagitan ng 10:00-11:00 pm MDT, isang sunog ang sinimulan ng mga preso sa looban ng bilangguan.）
- 71.14：你手上的水分会与外层发生反应，这样会形成一层类似外壳的东西，感觉十分有趣。 → Ang tubig sa iyong kamay ay magre-react sa panlabas na bahagi, kaya mabubuo ang isang bagay na parang balot, at napakasa（参考：Ang halumigmig sa iyong mga kamay ay magkakaroon ng reaksyon sa panlabas na mga suson, na magiging kakatwa ang pakiramda）
</details>

工作流运行：云端运行 52427828448（提交 0f9db13）
