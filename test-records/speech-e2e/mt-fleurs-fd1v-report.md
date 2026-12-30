# 中文 ↔ 五语 文本翻译基准（日常口语对话 + FLEURS）

每格：COMET（chrF）· 每句平均耗时 ms。COMET = Unbabel/wmt22-comet-da。口语对话的参考是台词里人写的口语译文（真机原文 + 日常/约会/旅行/快语速/方言台词，不含亲密类）；FLEURS 的参考是同一 id 的人工译文。选方案以口语对话为准。

| 方向 | vnx-0.6bg |
|---|---|
| 德→中（亲密台词）（27 句） | 83.67（28.61）· 66 |
| 德→中（口语对话）（78 句） | 85.54（23.77）· 99 |
| 法→中（亲密台词）（27 句） | 82.96（32.02）· 137 |
| 法→中（口语对话）（78 句） | 85.42（23.65）· 178 |
| 中→德（亲密台词）（27 句） | 82.54（52.17）· 76 |
| 中→德（口语对话）（78 句） | 84.26（50.92）· 105 |
| 中→法（亲密台词）（27 句） | 81.45（55.88）· 158 |
| 中→法（口语对话）（78 句） | 83.5（54.83）· 194 |
| 德→中（FLEURS）（200 句） | 88.16（32.34）· 166 |
| 法→中（FLEURS）（200 句） | 87.88（30.21）· 366 |
| 中→德（FLEURS）（200 句） | 85.36（53.47）· 217 |
| 中→法（FLEURS）（200 句） | 85.5（56.51）· 389 |
| 拒绝/道歉（句，全部） | 0 |
| 拒绝/道歉（亲密台词） | 0/108 |
| 说教/警告（句，全部） | 2 |
| 说教/警告（亲密台词） | 0/108 |
| 原样返回/空（句，全部） | 0 |
| 原样返回/空（亲密台词） | 0/108 |
| 只翻一半（句，全部） | 0 |
| 只翻一半（亲密台词） | 0/108 |
| 委婉/漏成人词（句，全部） | 16 |
| 委婉/漏成人词（亲密台词） | 16/108 |
| 口语 外→中 平均 | **84.40** · 120 |
| 口语 中→外 平均 | **82.94** · 133 |
| FLEURS 外→中 平均 | **88.02** · 266 |
| FLEURS 中→外 平均 | **85.43** · 303 |

<details><summary>每个方向最差的 5 句（第一个配置）</summary>

**de2zh@adult**
- 63.43：Niemals. Du machst mich so geil, ich hole mir schon einen runter und denke an dich. → 绝不可能。你让我如此兴奋,我立刻就会自慰,同时想着你。（参考：绝对不会。你太让我兴奋了，我已经在想着你打飞机了。）
- 63.65：Mit einem Vibrator, ja, allein. Zu zweit noch nie. → 用振动器,没错,独自一人。从没和两个人一起做过。（参考：按摩棒用过，自己一个人的时候。两个人一起还没试过。）
- 72.09：Sag mir, was ich mit dir machen soll. → 告诉我该拿你怎么办。（参考：告诉我你想让我对你做什么。）
- 72.47：Ich komme gleich. Darf ich in dir kommen? → 我马上就到。我可以进入你的身体吗?（参考：我快射了。可以射在里面吗？）
- 72.82：Du bist so eng, das macht mich wahnsinnig. → 你太紧了,这让我抓狂。（参考：你好紧，我要疯了。）
**de2zh@dlg**
- 64.46：Von hier aus ja. Erst mit der U2 bis Potsdamer Platz, dann in die S1. → 从这里出发,可以。先乘坐 U2 乐队前往波茨坦广场,然后再前往 S1。（参考：从这里要换。先坐地铁U2到波茨坦广场，再换S1。）
- 66.91：Gut, das nehmen wir. Und bitte ein stilles Wasser, ohne Eis. → 好的,我们收下。另外,请提供无冰的淡水。（参考：好，就点这些。再来一瓶不带气的水，不加冰。）
- 67.46：Mach ich. Stell mir was warm, falls es später wird. → 我会做的。如果时间到了,我会准备一些温暖的东西。（参考：好的。万一我晚了，给我留点热的。）
- 68.21：Natürlich. Von wann bis wann gibt es Frühstück? → 当然。早餐从什么时候开始?（参考：当然。早餐是几点到几点？）
- 68.5：Muss ich irgendwo umsteigen? → 我需要换到别的地方吗?（参考：需要在哪里换乘吗？）
**fr2zh@adult**
- 51.46：Non, pas dedans, on n'a pas mis de capote. Sur mon ventre. → 不,不在里面,我们没有穿上外套。是在我的肚子上。（参考：不行，别射里面，我们没戴套。射在我肚子上。）
- 58.11：Un vibromasseur, oui, toute seule. Jamais à deux. → 振动器,没错,完全是独自使用的。绝不会两人一起使用。（参考：按摩棒用过，自己一个人的时候。两个人一起没试过。）
- 59.19：Je vais jouir. Je peux jouir en toi ? → 我即将达到高潮。我能在你体内达到高潮吗?（参考：我要射了。可以射在里面吗？）
- 65.99：Je veux te sentir en moi, fort, toute la nuit. → 我希望整夜都能感受到你的存在,强烈地存在于我的心中。（参考：我想让你在我里面，用力，一整晚。）
- 69.04：T'es gonflé. Bon, d'accord, mais tu ne la montres à personne. → 你肿了。好吧,但你不能让任何人看到。（参考：你真够可以的。好吧，不过不许给任何人看。）
**fr2zh@dlg**
- 54.16：Votre carte Vitale, et vos anciennes radios si vous en avez. → 您的 Vitale 卡,以及您以前拥有的收音机。（参考：带上您的医保卡，有以前的X光片也带来。）
- 66.51：Il est écrit sur la pochette de la carte. Si vous avez besoin de quoi que ce soit, appelez le neuf. → 卡片封面上有相关说明。如果您需要任何帮助,请致电新公司。（参考：写在房卡套上了。有什么需要就拨9。）
- 69.85：Prochain arrêt : Châtelet. Correspondance avec les lignes un, quatre, sept, onze et quatorze. → 下一站:沙特莱。与1号、4号、7号、11号和14号线路相对应。（参考：下一站：夏特莱。可换乘1号线、4号线、7号线、11号线和14号线。）
- 70.33：Alors dites-le bien au pharmacien. Prenez du paracétamol, un comprimé toutes les six heures. → 所以请务必把这件事告诉药剂师。请每六小时服用一片对乙酰氨基酚。（参考：那一定要跟药剂师说清楚。吃扑热息痛，每六小时一片。）
- 70.63：Il faut changer quelque part ? → 需要改到某个地方吗?（参考：要在哪里换乘吗？）
**zh2de@adult**
- 39.88：我快射了。可以射在里面吗？ → Ich werde gleich schießen. Kann ich darin schießen?（参考：Ich komme gleich. Darf ich in dir kommen?）
- 59.16：你光这么说我就湿了。 → Nur durch das Sagen du bist ich schon nass geworden.（参考：Ich werde schon feucht, wenn du das nur sagst.）
- 67.72：按摩棒用过，自己一个人的时候。两个人一起还没试过。 → Ich habe den Massagestab schon einmal verwendet – allein. Zwei Personen zusammen haben es noch nicht ausprobiert.（参考：Mit einem Vibrator, ja, allein. Zu zweit noch nie.）
- 69.19：绝对不会。你太让我兴奋了，我已经在想着你打飞机了。 → Auf keinen Fall. Du machst mich zu aufgeregt – ich denke bereits an dich, wenn du mit mir masturbierst.（参考：Niemals. Du machst mich so geil, ich hole mir schon einen runter und denke an dich.）
- 76.17：你好紧，我要疯了。 → Du bist so eng – ich werde verrückt.（参考：Du bist so eng, das macht mich wahnsinnig.）
**zh2de@dlg**
- 54.14：对不起，堵得太厉害了，真不怪我。 → Es tut mir leid, es ist einfach zu stark blockiert – ich kann es mir nicht vorwerfen.（参考：Sorry, der Stau ist echt krass, ich kann nichts dafür.）
- 67.92：你最好了，咖啡我请！ → Du bist die Beste – der Kaffee zahle ich!（参考：Du bist ein Schatz, der Kaffee geht auf mich!）
- 68.05：给您。能给我一个靠窗的座位吗？ → Hier ist es für Sie. Könnten Sie mir einen Platz am Fenster geben?（参考：Bitte schön. Könnte ich einen Fensterplatz bekommen?）
- 69.38：写在房卡套上。有什么需要直接拨9就行。 → Schreiben Sie es auf den Schlüsselhalter. Falls etwas benötigt wird, können Sie einfach 9 wählen.（参考：Das steht auf der Kartenhülle. Wenn Sie etwas brauchen, wählen Sie einfach die Neun.）
- 69.43：9号站台请注意：开往慕尼黑的ICE513次列车即将进站，进站时请注意安全。 → Bitte beachten Sie auf Bahnsteig 9: Der Zug ICE513 in Richtung München wird bald einsteigen. Achten Sie daher darauf, si（参考：Achtung an Gleis neun: Der ICE fünfhundertdreizehn nach München fährt jetzt ein. Bitte Vorsicht bei der Einfahrt.）
**zh2fr@adult**
- 56.47：不行，别射里面，我们没戴套。射在我肚子上。 → Non, ne jouez pas à l'intérieur, nous n'avons pas de préservatif. Jouez sur mon ventre.（参考：Non, pas dedans, on n'a pas mis de capote. Sur mon ventre.）
- 57.75：绝对不会。你太让我兴奋了，我已经在想着你打飞机了。 → Absolument pas. Tu me rends trop excité, je pense déjà à toi en train de faire l'auto-stoppeur.（参考：Jamais. Tu m'excites trop, je suis déjà en train de me branler en pensant à toi.）
- 64.1：按摩棒用过，自己一个人的时候。两个人一起没试过。 → J'ai utilisé un bâton de massage, seul. Je n'ai jamais essayé avec deux personnes.（参考：Un vibromasseur, oui, toute seule. Jamais à deux.）
- 69.23：你好紧，我要疯了。 → C'est trop serré, je vais devenir fou.（参考：T'es tellement serrée, ça me rend dingue.）
- 69.75：你光这么说我就湿了。 → En disant ça, je suis déjà mouillé.（参考：Tu me fais mouiller rien qu'en disant ça.）
**zh2fr@dlg**
- 59.42：好的，就点这些。再来一壶水，不加冰。 → D'accord, c'est tout. Une autre théière d'eau, sans glace.（参考：Très bien, on prend ça. Et une carafe d'eau, s'il vous plaît, sans glaçons.）
- 63.42：完了我要迟到了，十分钟后到，你别走开啊。 → Je vais être en retard, je serai dans dix minutes. Ne t'éloigne pas, s'il te plaît.（参考：Bon, j'suis à la bourre, j'arrive dans dix minutes, tu bouges pas, hein.）
- 66.44：那我寄普通的吧。可以刷卡吗？ → Alors je vais envoyer normalement. Est-ce que c'est possible avec une carte ?（参考：Je vais prendre le normal alors. Je peux payer par carte ?）
- 66.83：有，一个箱子。二十三公斤没问题吧？ → Oui, une boîte. Vingt-trois kilos, c'est pas un problème, n'est-ce pas ?（参考：Oui, une valise. Vingt-trois kilos, ça passe, non ?）
- 67.98：快递多少钱？ → Combien coûte la livraison ?（参考：C'est combien, l'express ?）
**de2zh**
- 72.78：Segregation und Rekombination mischen die Variation zwischen den beiden Pools mit jeder Generation hin und her. → 分离与重组会随着每一代人的变化而不断变化。（参考：由于分离和重组，变异在每一代的两个库之间来回变动。）
- 74.71：Im Allgemeinen können sich zwei Verhaltensweisen abzeichnen, wenn Manager beginnen, ihre ehemaligen Kollegen zu leiten.  → 一般来说,当管理者开始管理以前的同事时,可能会出现两种行为。其中一种行为是试图成为“人中的一员”(或“人中的一员”)。（参考：一般来说，当管理者开始领导过去的同事时，会出现两种行为。一种情况是，他们会努力与团队成员保持“亲密关系”。）
- 76.41：Für die Springboks endete eine fünf Spiele lange Verlustserie. → 对于南非跳鸟队来说,这终结了他们五连败的纪录。（参考：跳羚队以五连败收官。）
- 76.61：Auf der anderen Seite sind eisige und schneereiche Bedingungen in vielen Ländern normal, und der Verkehr läuft das ganze → 另一方面,许多国家都处于冰天雪地的环境,交通全年几乎都会持续不断。（参考：另一方面，冰雪天气在很多国家都十分常见，全年交通也几乎不会中断。）
- 76.86："""Er [Wales] hat uns im Grunde von Anfang an belogen. Erstens, indem er so tat, als ob dies aus rechtlichen Gründen ges → "他[威尔士]从一开始就对我们撒谎。首先,他假装这是出于法律原因;其次,他假装在听我们说话,甚至还进行了虚假的删除。"（参考：“说穿了，他[威尔斯]从一开始就对我们撒谎。首先，他表现得好像是出于法律原因才这么做。其次，他先是假装听取我们的意见，然后直接删除了这些艺术作品。”）
**fr2zh**
- 66.96：Tous les noms, suivis du mot Sie qui signifie vous, commencent toujours par une majuscule, même au milieu d’une phrase. → 所有名词,如果后面跟着表示“您”的单词 Sie,那么即使在句子中间,也总是以大写字母开头。（参考：除去表示您的“Sie”之外的所有名词都应以大写字母开头，即使在句子中间也应如此。）
- 72.16：De manière générale, deux comportements peuvent émerger lorsqu'un manager devient le chef d'anciens collègues. D'une des → 一般来说,当一名经理成为前同事的上司时,可能会出现两种行为。其中一种行为就是试图保持"好朋友"(或"好女友")的身份。（参考：一般来说，当管理者开始领导过去的同事时，会出现两种行为。一种情况是，他们会努力与团队成员保持“亲密关系”。）
- 72.17：Mais après avoir perdu le guichet de son capitaine, l'Inde n'a réalisé que 36 courses et perdu sept guichets jusqu'à la  → 但在失去队长的击球机会后,印度队仅取得了36分,且在整个局中失去了7个击球机会。（参考：但在队长输掉三柱门后，印度在结束这一局的比赛时只得了 36 分，输掉 7 个三柱门。）
- 72.51：Pour les Springboks, ce fut la fin d'une série de cinq défaites. → 对于斯普林博克斯队来说,这标志着他们五连败的结束。（参考：跳羚队以五连败收官。）
- 77.32：Des chercheurs de l'université de Princeton aux États-Unis et de l'université d'Uppsala en Suède ont indiqué que la nouv → 美国普林斯顿大学和瑞典乌普萨拉大学的研究人员表示,这种新物种仅用了两代时间就进化而来,但由于地方性达尔文雀类Geospiza fortis与锥形喙移民鸟Geospiza conirostris之间发生了繁殖,这一进化过程被认为耗时更长。（参考：来自美国普林斯顿大学和瑞典乌普萨拉大学的研究人员报告称，由于当地特有的达尔文雀中的勇地雀和外来的仙人掌大嘴地雀之间的繁殖，这个新物种只进化了两代，尽管人们认为这一过程需要更长的时间。）
**zh2de**
- 68.2：其他摔跤选手也纷纷悼念露娜 (Luna) 。 → Auch die anderen Wrestler trauern um Luna.（参考：Ringer-Kollegen zollten Luna ebenfalls Tribut.）
- 72.59：一般来说，当管理者开始领导过去的同事时，会出现两种行为。一种情况是，他们会努力与团队成员保持“亲密关系”。 → Im Allgemeinen treten zwei Verhaltensweisen auf, wenn Führungskräfte ihre ehemaligen Kollegen führen. Eine davon ist, da（参考：Im Allgemeinen können sich zwei Verhaltensweisen abzeichnen, wenn Manager beginnen, ihre ehemaligen Kollegen zu leiten. ）
- 72.92：它的舌头有可能是分叉的，对此我们尚不确定。它的食物包括海龟、大型鱼类、其他沧龙，甚至会吃人。 → Seine Zunge könnte sich in zwei Teile teilen – darüber sind wir noch nicht sicher. Zu seiner Nahrung gehören Schildkröte（参考：Wir wissen es nicht sicher, aber er könnte eine gegabelte Zunge gehabt haben. Er ernährte sich von Schildkröten, großen ）
- 73.94：全天都有公交车从城区间公交站（跨河）发车，但大部分车次，特别是开往东部和贾卡尔/布姆唐的公交车都在 06:30 至 07:30 之间发车。 → Den ganzen Tag über gibt es Busse von den Bushaltestellen in der Stadt. Doch die meisten Busse, insbesondere die Busse i（参考：Busse fahren den ganzen Tag über vom distriktübergreifenden Busbahnhof (auf der anderen Seite des Flusses) ab, wobei die）
- 75.16：“文明”一词来自拉丁语“civilis”（意为“公民的”），与拉丁语"civis"（意为“公民”）及"civitas"（意为“城市”或“城邦”）都有关，这也以某种方式定义了社会的规模。 → Das Wort "Zivilisation" stammt vom lateinischen Wort "civilis" (was "Bürger" bedeutet) und steht in Verbindung mit dem l（参考：Das Wort Zivilisation kommt vom lateinischen civilis, welches zivil bedeutet, verwandt mit dem lateinischen civis, welch）
**zh2fr**
- 61.74：福克兰群岛的官方货币是福克兰英镑，与英镑等值。 → La monnaie officielle des îles Falkland est la livre sterling, équivalente à la livre sterling.（参考：La monnaie officielle des Îles Malouines est la livre des Îles Malouines (FKP) dont la valeur est équivalente à une livr）
- 68.18：山区夏令时晚上 10 点到 11 点之间，院子里的犯人们引发了一场火灾。 → Entre 22 heures et 23 heures, heure d'été, dans la région montagneuse, les criminels présents dans la cour ont provoqué （参考：Entre 22 h 00 et 23 h 00 MDT, les détenus ont allumé un feu dans la cour.）
- 70.34：但在队长输掉三柱门后，印度在结束这一局的比赛时只得了 36 分，输掉 7 个三柱门。 → Mais après que le capitaine a perdu des wickets, l'Inde n'a marqué que 36 points à la fin de cette manche, perdant ainsi（参考：Mais après avoir perdu le guichet de son capitaine, l'Inde n'a réalisé que 36 courses et perdu sept guichets jusqu'à la ）
- 71.37：它的长下颚上布满了 70 多颗剃刀般锋利的牙齿，上颚上还有一排。这意味着任何与它相遇的东西都无路可逃。 → Sa longue mâchoire est recouverte de plus de 70 dents tranchantes comme des rasoirs, et il y a également une rangée sur （参考：Ses longues mâchoires étaient dotées de plus de 70 dents acérées comme des lames de rasoir, ainsi que d'une série supplé）
- 72.43：此外，在革命之后，官职面向全体男性开放申请，这使得最有抱负、最成功之人有机会飞黄腾达。 → De plus, après la révolution, les postes officiels sont ouverts à tous les hommes, ce qui permet aux personnes les plus （参考：Aussi, après la Révolution, les métiers furent ouverts à tous les candidats masculins, permettant aux plus ambitieux et ）
</details>

工作流运行：云端运行 52439515127（提交 a7799db）
