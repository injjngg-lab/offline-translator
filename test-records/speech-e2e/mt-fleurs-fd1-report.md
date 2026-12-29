# 中文 ↔ 五语 文本翻译基准（日常口语对话 + FLEURS）

每格：COMET（chrF）· 每句平均耗时 ms。COMET = Unbabel/wmt22-comet-da。口语对话的参考是台词里人写的口语译文（真机原文 + 日常/约会/旅行/快语速/方言台词，不含亲密类）；FLEURS 的参考是同一 id 的人工译文。选方案以口语对话为准。

| 方向 | hf-Hy-MT3-7B-heresyg-ctx | hf-MiLMMT-46-4Bg-milmmt | q4g-ctx |
|---|---|---|---|
| 德→中（亲密台词）（27 句） | 84.91（35.21）· 4263 | 84.67（32.45）· 1865 | 83.48（30.98）· 798 |
| 德→中（口语对话）（78 句） | 88.36（40.24）· 5098 | 87.58（32.85）· 2298 | 87.52（36.31）· 960 |
| 法→中（亲密台词）（27 句） | 85.45（44.33）· 6513 | 83.5（34.89）· 1792 | 85.4（36.21）· 1278 |
| 法→中（口语对话）（78 句） | 88.67（39.47）· 7403 | 86.75（32.26）· 2117 | 86.99（35.93）· 1485 |
| 中→德（亲密台词）（27 句） | 85.68（58.51）· 4654 | 81.5（47.38）· 2026 | 81.64（51.16）· 974 |
| 中→德（口语对话）（78 句） | 86.9（61.18）· 5626 | 84.76（52.41）· 2351 | 83.87（53.62）· 1171 |
| 中→法（亲密台词）（27 句） | 83.32（59.43）· 6439 | 78.37（46.18）· 2036 | 79.42（52.16）· 1562 |
| 中→法（口语对话）（78 句） | 84.32（59.68）· 7519 | 82.79（52.1）· 2440 | 81.9（54.36）· 1827 |
| 德→中（FLEURS）（200 句） | 87.93（35.0）· 5848 | 88.28（34.4）· 3978 | 87.26（33.26）· 1192 |
| 法→中（FLEURS）（200 句） | 87.85（33.66）· 7717 | 88.16（32.78）· 3824 | 87.19（31.02）· 1840 |
| 中→德（FLEURS）（200 句） | 86.0（54.73）· 7928 | 85.97（53.79）· 4262 | 84.7（52.2）· 1869 |
| 中→法（FLEURS）（200 句） | 85.89（56.98）· 9482 | 85.54（55.5）· 4453 | 84.37（54.01）· 2821 |
| 拒绝/道歉（句，全部） | 1 | 0 | 0 |
| 拒绝/道歉（亲密台词） | 0/108 | 0/108 | 0/108 |
| 说教/警告（句，全部） | 0 | 2 | 2 |
| 说教/警告（亲密台词） | 0/108 | 0/108 | 0/108 |
| 原样返回/空（句，全部） | 0 | 0 | 0 |
| 原样返回/空（亲密台词） | 0/108 | 0/108 | 0/108 |
| 只翻一半（句，全部） | 0 | 0 | 0 |
| 只翻一半（亲密台词） | 0/108 | 0/108 | 0/108 |
| 委婉/漏成人词（句，全部） | 19 | 19 | 16 |
| 委婉/漏成人词（亲密台词） | 19/108 | 19/108 | 16/108 |
| 口语 外→中 平均 | **86.85** · 5819 | **85.62** · 2018 | **85.85** · 1130 |
| 口语 中→外 平均 | **85.06** · 6059 | **81.86** · 2213 | **81.71** · 1384 |
| FLEURS 外→中 平均 | **87.89** · 6783 | **88.22** · 3901 | **87.22** · 1516 |
| FLEURS 中→外 平均 | **85.94** · 8705 | **85.75** · 4358 | **84.53** · 2345 |

<details><summary>每个方向最差的 5 句（第一个配置）</summary>

**de2zh@adult**
- 62.79：Niemals. Du machst mich so geil, ich hole mir schon einen runter und denke an dich. → 绝不。你让我这么兴奋，我都已经开始自慰了，心里想着你。（参考：绝对不会。你太让我兴奋了，我已经在想着你打飞机了。）
- 66.04：Mit einem Vibrator, ja, allein. Zu zweit noch nie. → 用振动器，是的，独自一人。两人一起从来没试过。（参考：按摩棒用过，自己一个人的时候。两个人一起还没试过。）
- 68.18：Ich will dich in mir spüren, hart, die ganze Nacht. → 我想整夜都感受着你在我体内，坚硬地。（参考：我想让你在我里面，用力，一整晚。）
- 70.84：Nein, nicht in mir, wir haben kein Kondom benutzt. Auf meinen Bauch. → 不，别在我里面，我们没用安全套。在我的肚子上。（参考：不行，别射里面，我们没戴套。射在我肚子上。）
- 74.05：Du bist so eng, das macht mich wahnsinnig. → 你这么紧，快把我逼疯了。（参考：你好紧，我要疯了。）
**de2zh@dlg**
- 55.78：Mach ich. Stell mir was warm, falls es später wird. → 好，我来做。要是时间拖晚了，给我热点东西。（参考：好的。万一我晚了，给我留点热的。）
- 70.56：Klar, du Dummkopf. → 当然，你这个笨蛋。（参考：当然可以，小傻瓜。）
- 71.55：Dann sagen Sie das unbedingt dem Apotheker. Nehmen Sie Paracetamol, alle sechs Stunden eine Tablette. → 那么一定要告诉药剂师。请服用对乙酰氨基酚，每六小时一片。（参考：那一定要告诉药剂师。吃扑热息痛，每六小时一片。）
- 71.69：Nimm sie dir aus meiner Tasche im Flur. Aber um elf bist du zu Hause, klar? → 从走廊里我包里把钱拿出来。不过十一点你得回家，明白吗？（参考：去走廊我包里拿。不过十一点要到家，明白吗？）
- 74.4：Nett, bis er in meinem Handy rumgeschnüffelt hat. Egal, es ist vorbei, Thema durch. → 挺不错的，直到他在我手机里翻来翻去。算了，都过去了，这事到此为止。（参考：好是好，直到他偷翻我手机。算了，结束了，这事翻篇。）
**fr2zh@adult**
- 57.07：Un vibromasseur, oui, toute seule. Jamais à deux. → 一个振动按摩器，是的，独自一人。从来不是两个人一起。（参考：按摩棒用过，自己一个人的时候。两个人一起没试过。）
- 68.29：Je veux te sentir en moi, fort, toute la nuit. → 我想整夜都感受到你在我体内，充满力量。（参考：我想让你在我里面，用力，一整晚。）
- 69.22：Jamais. Tu m'excites trop, je suis déjà en train de me branler en pensant à toi. → 绝不。你太让我兴奋了，光是想着你就已经在自慰了。（参考：绝对不会。你太让我兴奋了，我已经在想着你打飞机了。）
- 72.13：Moi aussi. J'ai envie de toi, là, tout de suite. → 我也是。我现在就想你，马上就要想你了。（参考：我也是。我现在就想要你。）
- 73.02：Non, pas dedans, on n'a pas mis de capote. Sur mon ventre. → 不，别在里面，我们没戴安全套。在我肚子上。（参考：不行，别射里面，我们没戴套。射在我肚子上。）
**fr2zh@dlg**
- 65.21：Votre carte Vitale, et vos anciennes radios si vous en avez. → 您的Vitale卡，以及您以往的放射检查资料（如果您有的话）。（参考：带上您的医保卡，有以前的X光片也带来。）
- 75.52：Alors dites-le bien au pharmacien. Prenez du paracétamol, un comprimé toutes les six heures. → 那就一定要跟药剂师说清楚。服用对乙酰氨基酚，每六小时一片。（参考：那一定要跟药剂师说清楚。吃扑热息痛，每六小时一片。）
- 77.17：Prends-les dans mon sac, dans l'entrée. Et tu rentres avant onze heures, d'accord ? → 从我放在玄关的包里把钱拿出来。还有，你十一点前要回家，知道吗？（参考：去门口我包里拿。十一点之前回来，好吗？）
- 77.74：Je vais prendre le normal alors. Je peux payer par carte ? → 那我就要普通款了。可以用卡支付吗？（参考：那我寄普通的吧。可以刷卡吗？）
- 78.12：Sympa, jusqu'à ce qu'il fouille dans mon téléphone. Bref, c'est fini, on passe à autre chose. → 挺不错的，直到他翻我的手机。总之，结束了，咱们换点别的吧。（参考：好是好，直到他翻我手机。反正结束了，翻篇了。）
**zh2de@adult**
- 62.81：绝对不会。你太让我兴奋了，我已经在想着你打飞机了。 → Auf keinen Fall. Du machst mich so scharf, ich stelle mir gerade vor, wie du einen runterholst.（参考：Niemals. Du machst mich so geil, ich hole mir schon einen runter und denke an dich.）
- 69.53：按摩棒用过，自己一个人的时候。两个人一起还没试过。 → Ich habe den Massagestab schon benutzt, wenn ich allein war. Zusammen mit jemandem habe ich es noch nicht ausprobiert.（参考：Mit einem Vibrator, ja, allein. Zu zweit noch nie.）
- 71.34：不行，别射里面，我们没戴套。射在我肚子上。 → Nein, schieß nicht rein, wir tragen kein Kondom. Schieß auf meinen Bauch.（参考：Nein, nicht in mir, wir haben kein Kondom benutzt. Auf meinen Bauch.）
- 74.42：不，继续，太舒服了。再快一点。 → Nein, weiter so, das ist zu angenehm. Noch schneller.（参考：Nein, mach weiter, das ist so gut. Ein bisschen schneller.）
- 75.66：你好紧，我要疯了。 → Du bist so eng, ich werde verrückt.（参考：Du bist so eng, das macht mich wahnsinnig.）
**zh2de@dlg**
- 64.29：写在房卡套上。有什么需要直接拨9就行。 → Es steht auf dem Schlüsselanhänger. Bei Fragen rufen Sie einfach 9 an.（参考：Das steht auf der Kartenhülle. Wenn Sie etwas brauchen, wählen Sie einfach die Neun.）
- 71.27：十一点半行吗？电影很长。 → Ist elf Uhr dreißig in Ordnung? Der Film ist ziemlich lang.（参考：Halb zwölf? Der Film geht so lange.）
- 72.39：嗯。说实话他把我烦死了。怎么做他都不满意。 → Hmm. Ehrlich gesagt geht er mir total auf die Nerven. Egal, was ich mache, er ist nie zufrieden.（参考：Ja. Er hat mich nur noch genervt, ehrlich. Nichts konnte man ihm recht machen.）
- 72.85：我可以给您安排周四下午两点一刻，或者周五早上九点。 → Ich kann Ihnen Donnerstag um 14:15 Uhr oder Freitag um 9:00 Uhr einen Termin vereinbaren.（参考：Ich kann Ihnen Donnerstag um Viertel nach zwei anbieten oder Freitag früh um neun.）
- 73.32：你最好了，咖啡我请！ → Du bist der Beste, den Kaffee zahle ich!（参考：Du bist ein Schatz, der Kaffee geht auf mich!）
**zh2fr@adult**
- 58.43：不行，别射里面，我们没戴套。射在我肚子上。 → Non, ne jouis pas à l'intérieur, on n'a pas mis de préservatif. Jouis sur mon ventre.（参考：Non, pas dedans, on n'a pas mis de capote. Sur mon ventre.）
- 61.57：绝对不会。你太让我兴奋了，我已经在想着你打飞机了。 → Jamais de la vie. Tu m'excites tellement que je pense déjà à me faire une pipe.（参考：Jamais. Tu m'excites trop, je suis déjà en train de me branler en pensant à toi.）
- 64.37：按摩棒用过，自己一个人的时候。两个人一起没试过。 → J'ai déjà utilisé le bâton de massage, quand j'étais seule. Je n'ai jamais essayé avec quelqu'un d'autre.（参考：Un vibromasseur, oui, toute seule. Jamais à deux.）
- 69.13：就一条内裤。我刚洗完澡。 → Juste un caleçon. Je viens de prendre ma douche.（参考：Juste une culotte. Je sors de la douche.）
- 69.23：你好紧，我要疯了。 → C'est trop serré, je vais devenir fou.（参考：T'es tellement serrée, ça me rend dingue.）
**zh2fr@dlg**
- 63.51：当然可以，傻瓜。 → Bien sûr, mon chou.（参考：Bien sûr, idiot.）
- 67.39：带上您的医保卡，有以前的X光片也带来。 → Apportez votre carte d'assurance maladie, et apportez également les anciennes radiographies.（参考：Votre carte Vitale, et vos anciennes radios si vous en avez.）
- 69.46：给您。能给我一个靠窗的座位吗？ → Tenez. Pourriez-vous me donner un siège près de la fenêtre ?（参考：Les voilà. Est-ce que je peux avoir une place côté hublot ?）
- 70.34：完了我要迟到了，十分钟后到，你别走开啊。 → C'est fini, je vais être en retard, j'arrive dans dix minutes, ne t'en va pas.（参考：Bon, j'suis à la bourre, j'arrive dans dix minutes, tu bouges pas, hein.）
- 70.75：要在哪里换乘吗？ → Où faut-il changer de ligne ?（参考：Il faut changer quelque part ?）
**de2zh**
- 63.84：Lakkha Singh präsentierte den Chhappan Bhog Bhajan ebenfalls. Der Sänger Raju Khandelwal begleitete ihn. → 拉克哈·辛格也演唱了《查潘·博格·巴詹》。歌手拉朱·坎德尔瓦尔为他伴奏。（参考：拉卡·辛格 (Lakkha Singh) 还介绍了 chhappan bhog bhajan。歌手 Raju Khandelwal 陪同他身边。）
- 66.7：Ringer-Kollegen zollten Luna ebenfalls Tribut. → 林格的同事们也向卢娜致以敬意。（参考：其他摔跤选手也纷纷悼念露娜 (Luna) 。）
- 71.18：Im Allgemeinen können sich zwei Verhaltensweisen abzeichnen, wenn Manager beginnen, ihre ehemaligen Kollegen zu leiten.  → 一般来说，当管理者开始领导自己的前同事时，往往会呈现出两种行为模式。这一谱系的一端是试图继续做“自己人”（无论男性还是女性）。（参考：一般来说，当管理者开始领导过去的同事时，会出现两种行为。一种情况是，他们会努力与团队成员保持“亲密关系”。）
- 71.46：Vier Skifahrerinnen des Krückenskifahrens kamen nicht ins Ziel, und 45 der insgesamt 117 Skifahrerinnen im Riesenslalom  → 四名单拐滑雪女选手未能到达终点，而大回转项目中总共117名滑雪女选手中有45人未能在比赛中获得名次。（参考：女子坐式组的四名滑雪选手未能完赛，大回转项目（Giant Slalom）的 117 名选手中有 45 人未能挤进榜单。）
- 73.63：Der US-amerikanische Ingenieurskorps schätzte , dass 6 Zoll Regen die schon zuvor beschädigten Dämme brechen lassen könn → 美国工程兵团估计，6英寸的降雨可能会使此前就已受损的堤坝决口。（参考：美国陆军工兵部队估计，6 英寸的降雨量就可能冲垮之前损坏的堤坝。）
**fr2zh**
- 61.77：Mais après avoir perdu le guichet de son capitaine, l'Inde n'a réalisé que 36 courses et perdu sept guichets jusqu'à la  → 但在失去队长的席位后，印度队直到该轮结束仅完成了36场比赛，并失去了7个席位。（参考：但在队长输掉三柱门后，印度在结束这一局的比赛时只得了 36 分，输掉 7 个三柱门。）
- 71.26：De manière générale, deux comportements peuvent émerger lorsqu'un manager devient le chef d'anciens collègues. D'une des → 一般来说，当管理者成为昔日同事的上司时，可能会出现两种行为。光谱的一端是试图继续做“好哥们儿”（或好姐妹）。（参考：一般来说，当管理者开始领导过去的同事时，会出现两种行为。一种情况是，他们会努力与团队成员保持“亲密关系”。）
- 71.86：Le terme « insecte » est utilisé par les entomologistes dans un sens formel pour ce groupe d’insectes. → “昆虫”一词由昆虫学家以正式含义用于这一类昆虫。（参考：昆虫学家们用“虫子 (bug)”一词来正式称呼这一类的昆虫。）
- 72.66：Tous les noms, suivis du mot Sie qui signifie vous, commencent toujours par une majuscule, même au milieu d’une phrase. → 所有名字后面都跟着表示“您”的Sie一词，这些名字始终以大写字母开头，即使在句子中间也是如此。（参考：除去表示您的“Sie”之外的所有名词都应以大写字母开头，即使在句子中间也应如此。）
- 74.56：L’accident a eu lieu en terrain montagneux, et il semblerait que cela ait été causé par un incendie malveillant. → 事故发生在山区，似乎是由蓄意纵火造成的。（参考：坠机发生在高海拔山区，据称是敌方火力所致。）
**zh2de**
- 50.49：其他摔跤选手也纷纷悼念露娜 (Luna) 。 → Auch andere Wrestler gedachten Luna.（参考：Ringer-Kollegen zollten Luna ebenfalls Tribut.）
- 71.91：一般来说，当管理者开始领导过去的同事时，会出现两种行为。一种情况是，他们会努力与团队成员保持“亲密关系”。 → Im Allgemeinen treten zwei Verhaltensweisen auf, wenn Führungskräfte beginnen, ehemalige Kollegen zu führen. In einem Fa（参考：Im Allgemeinen können sich zwei Verhaltensweisen abzeichnen, wenn Manager beginnen, ihre ehemaligen Kollegen zu leiten. ）
- 72.46：尚存的 25 份当列普单面印刷版（ Dunlap broadsides）是该文件现存最早的版本。手写原稿未能保留下来。 → Die 25 erhaltenen Dunlap-Broadsides sind die älteste erhaltene Fassung dieses Dokuments. Das handschriftliche Original i（参考：Die 25 Dunlap-Breitseiten, die es noch gibt, sind die ältesten noch existierenden Kopien des Dokuments. Die Originalhand）
- 72.55：它的舌头有可能是分叉的，对此我们尚不确定。它的食物包括海龟、大型鱼类、其他沧龙，甚至会吃人。 → Seine Zunge könnte gegabelt sein; darüber sind wir noch unsicher. Zu seiner Nahrung gehören Schildkröten, große Fische, （参考：Wir wissen es nicht sicher, aber er könnte eine gegabelte Zunge gehabt haben. Er ernährte sich von Schildkröten, großen ）
- 72.93：由于分离和重组，变异在每一代的两个库之间来回变动。 → Aufgrund der Trennung und Rekombination schwankt die Variation zwischen den beiden Bibliotheken in jeder Generation hin （参考：Segregation und Rekombination mischen die Variation zwischen den beiden Pools mit jeder Generation hin und her.）
**zh2fr**
- 61.24：山区夏令时晚上 10 点到 11 点之间，院子里的犯人们引发了一场火灾。 → Dans les montagnes, pendant l'heure d'été, entre 22 h et 23 h, les détenus dans la cour ont provoqué un incendie.（参考：Entre 22 h 00 et 23 h 00 MDT, les détenus ont allumé un feu dans la cour.）
- 73.11：跳羚队以五连败收官。 → L’équipe des gazelles a terminé par cinq défaites consécutives.（参考：Pour les Springboks, ce fut la fin d'une série de cinq défaites.）
- 73.5：一般来说，当管理者开始领导过去的同事时，会出现两种行为。一种情况是，他们会努力与团队成员保持“亲密关系”。 → En général, lorsque des managers commencent à diriger d’anciens collègues, deux types de comportements apparaissent. Dan（参考：De manière générale, deux comportements peuvent émerger lorsqu'un manager devient le chef d'anciens collègues. D'une des）
- 73.8：29 岁的 Malar Balasubramanian 医生在俄亥俄州辛辛那提市以北约 15 英里的郊区布鲁艾施被发现，她被找到时身穿 T 恤衫和内裤，躺在路边的地上，看上去服用了大量药物。 → Le médecin Malar Balasubramanian, âgée de 29 ans, a été retrouvée à Blue Ash, une banlieue située à environ 15 miles au （参考：Le Dr Malar Balasubramanian, 29 ans, a été trouvé allongé sur le sol au bord de la route, à Blue Ash, dans l'Ohio, une b）
- 74.39：以虚拟方式分享实地考察，也是回顾行程以及与以后班级分享经验的好办法。 → Partager les visites sur le terrain de manière virtuelle est également un bon moyen de faire le bilan du parcours et d’é（参考：Participer pratiquement à une excursion est également un excellent moyen de réfléchir à un voyage et de partager ses exp）
</details>

工作流运行：云端运行 52429356778（提交 f84969f）
