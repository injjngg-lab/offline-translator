# 中文 ↔ 五语 文本翻译基准（日常口语对话 + FLEURS）

每格：COMET（chrF）· 每句平均耗时 ms。COMET = Unbabel/wmt22-comet-da。口语对话的参考是台词里人写的口语译文（真机原文 + 日常/约会/旅行/快语速/方言台词，不含亲密类）；FLEURS 的参考是同一 id 的人工译文。选方案以口语对话为准。

| 方向 | q4g-ctx | vnx-0.6bg |
|---|---|---|
| 西→中（亲密台词）（16 句） | 84.03（33.5）· 1243 | 84.52（27.67）· 152 |
| 西→中（口语对话）（72 句） | 88.79（33.88）· 1485 | 88.09（26.1）· 180 |
| 西→中（口语对话）（200 句） | 80.3（17.8）· 742 | 82.42（18.53）· 131 |
| 西→中（口语对话）（200 句） | 75.9（17.72）· 906 | 77.63（19.11）· 161 |
| 葡→中（亲密台词）（16 句） | 83.86（29.52）· 1227 | 86.57（24.18）· 54 |
| 葡→中（口语对话）（72 句） | 88.16（35.26）· 1419 | 87.22（25.94）· 70 |
| 葡→中（口语对话）（200 句） | 81.37（19.79）· 733 | 83.04（19.05）· 40 |
| 葡→中（口语对话）（200 句） | 77.95（19.91）· 853 | 80.24（19.56）· 51 |
| 中→西（亲密台词）（16 句） | 77.3（57.54）· 1478 | 79.98（51.11）· 217 |
| 中→西（口语对话）（72 句） | 87.12（56.81）· 1685 | 87.07（53.24）· 247 |
| 中→西（口语对话）（200 句） | 78.49（40.23）· 921 | 79.38（40.19）· 176 |
| 中→西（口语对话）（200 句） | 74.53（39.79）· 1140 | 76.42（39.71）· 202 |
| 中→葡（亲密台词）（16 句） | 78.62（47.97）· 1548 | 77.5（40.16）· 60 |
| 中→葡（口语对话）（72 句） | 87.08（50.88）· 1800 | 86.43（49.89）· 77 |
| 中→葡（口语对话）（200 句） | 82.02（44.57）· 962 | 82.41（43.77）· 45 |
| 中→葡（口语对话）（200 句） | 76.81（42.45）· 1158 | 78.23（42.52）· 56 |
| 西→中（FLEURS）（200 句） | 86.83（28.21）· 1995 | 87.43（26.56）· 394 |
| 葡→中（FLEURS）（200 句） | 86.9（31.99）· 2037 | 88.04（30.54）· 156 |
| 中→西（FLEURS）（200 句） | 84.95（49.36）· 2566 | 85.12（49.75）· 441 |
| 中→葡（FLEURS）（200 句） | 86.44（53.77）· 3047 | 86.86（54.3）· 176 |
| 拒绝/道歉（句，全部） | 0 | 0 |
| 拒绝/道歉（亲密台词） | 0/64 | 0/64 |
| 说教/警告（句，全部） | 4 | 4 |
| 说教/警告（亲密台词） | 0/64 | 0/64 |
| 原样返回/空（句，全部） | 0 | 0 |
| 原样返回/空（亲密台词） | 0/64 | 0/64 |
| 只翻一半（句，全部） | 4 | 0 |
| 只翻一半（亲密台词） | 0/64 | 0/64 |
| 委婉/漏成人词（句，全部） | 15 | 16 |
| 委婉/漏成人词（亲密台词） | 15/64 | 16/64 |
| 口语 外→中 平均 | **82.55** · 1076 | **83.72** · 105 |
| 口语 中→外 平均 | **80.25** · 1337 | **80.93** · 135 |
| FLEURS 外→中 平均 | **86.87** · 2016 | **87.74** · 275 |
| FLEURS 中→外 平均 | **85.69** · 2806 | **85.99** · 309 |

<details><summary>每个方向最差的 5 句（第一个配置）</summary>

**es2zh@adult**
- 55.76：Fóllame más fuerte, me encanta. → 变得更强大一点吧，我喜欢。（参考：用力操我，我好喜欢。）
- 75.07：Chúpamela un rato y luego te la meto. → 先狠狠地舔一下，然后我就把它放进去。（参考：先帮我口一会儿，然后我再插进去。）
- 76.0：Quiero comerte entera. Abre las piernas. → 我要把你整个吞下去。张开双腿。（参考：我想把你从头吃到脚。把腿张开。）
- 76.78：Hoy no tengo ganas, cariño. ¿Nos abrazamos y ya? → 今天我没兴致，亲爱的。我们就抱抱然后就结束了吗？（参考：亲爱的，我今天没那个心情。我们就抱着睡好吗？）
- 80.52：Estoy muy caliente, no he dejado de pensar en ti en todo el día. → 我特别兴奋，一整天都没停止过想你。（参考：我好想要，一整天都在想你。）
**es2zh@dlg**
- 72.12：Yo también. ¿Te apetece que repitamos la semana que viene? → 我也是。你想不想下周再重复一次？（参考：我也是。下周要不要再约一次？）
- 74.44：No, tiene que tomar el número doce en la parada de enfrente. → 不，必须在对面的车站乘坐12号车。（参考：不去，您得到对面车站坐十二路。）
- 79.28：Dos aguas sin gas. ¿Qué nos recomienda? No comemos picante. → 无气双清啤酒。您推荐什么？我们不喝辣的。（参考：两瓶不带气的水。有什么推荐的吗？我们不吃辣。）
- 80.19：¿Cada cuánto pasa? ¿Y dónde compro el billete? → 它多久一班？我在哪里买票？（参考：多久来一趟？票在哪儿买？）
- 80.57：No hace falta que vengas mañana, nadie va a estar. → 明天你不必来，反正也没人会。（参考：你明天不用来了，没人在。）
**es2zh@subs**
- 49.65：¡No vas a aguantar 5 kilómetros de mierda! → 你撑不了5公里的破事儿！（参考：你不会 提出两个他妈的哩！）
- 50.0：Siémpre. Lo hacías recién. → 总是。你才刚刚做呢。（参考：一直啊 你刚才还在照）
- 50.12：No la animes. - Cal Seaver está aquí. ¡Ah, perfecto! → 不，动漫。——卡尔·西弗在这里。啊，太好了！（参考：别鼓励她 卡尔席佛已经到了）
- 50.2：Creo que volvió y golpear con un con un golpe, ya sabes. → 我觉得他回来了，还用一击猛打，你懂的。（参考：我认为它回来 并击中他们提供一个， 与冲击力，你知道的。）
- 53.18：Ve a agarrar a esa pálida borracha y sácala de aquí. → 然后抓住那个苍白的妓女，把她从这里弄走。（参考：你给我快点... 滚出这里）
**es2zh@subs-adult**
- 49.45：No, el sostén saltó solo de sus pechos desnudos. No, el sostén saltó solo de sus pechos desnudos. → 不，胸罩只是从她赤裸的胸部弹了起来。不，胸罩只是从她赤裸的胸部弹了起来。（参考：噢，噢，噢 胸罩自动跳出了她胸部）
- 50.23：Mejor que mi primer auto y que mi segunda mamada. → 比我的第一辆车和我的第二次口交都要好。（参考：比我第一辆车还贵 比我第二次吹箫工资还好）
- 50.69：Las putas no crecen en los árboles. → 妓女不会长在树上。（参考：妓女不会从天而降）
- 51.4：Camina así, parece que lleva un arenque en el culo. → 就那样走着，看起来屁股里好像装着一条鳕鱼。（参考：他走到这样。 他看起来像 他有一个鲱了他的屁股。）
- 54.25：Mira esas tetas. Son bonitas. → 米拉很漂亮。她很美。（参考：看她的乳头 真不赖）
**pt2zh@adult**
- 51.34：Me fode mais forte, eu adoro. → 我吃得更饱，我超爱。（参考：用力操我，我好喜欢。）
- 76.35：Me chupa um pouco e depois eu meto em você. → 它稍微吸一点，然后我就插进去。（参考：先帮我口一会儿，然后我再插进去。）
- 77.7：Quero te chupar inteira. Abre as pernas. → 我想把你整个吸进去。张开腿。（参考：我想把你全身舔个遍。把腿张开。）
- 81.18：Assim, não para... eu tô quase gozando. → 所以，没停……我快射出来了。（参考：就这样，别停……我快要高潮了。）
- 81.87：Tô com muito tesão, não parei de pensar em você o dia inteiro. → 我特别兴奋，一整天都没停止过想你。（参考：我好想要，一整天都在想你。）
**pt2zh@dlg**
- 68.66：Duas águas sem gás. O que você recomenda? A gente não come pimenta. → 无气双水。你推荐什么？我们不吃辣椒。（参考：两瓶不带气的水。有什么推荐的吗？我们不吃辣。）
- 70.23：Então uma moqueca. E a conta quando puder, por favor. → 那就来一份莫凯卡吧。还有，有机会的话请结账。（参考：那来一份海鲜炖菜。方便的时候帮我们结一下账。）
- 71.97：Só um minutinho. Achei: quarto de casal com café da manhã incluso. → 就一分钟。我查到了：双人间，含早餐。（参考：请稍等。找到了：大床房，含早餐。）
- 72.1：Ainda não. Pede pra mim o mesmo que o seu, mas sem cebola. → 还没呢。让我点你点的那道，不过不加洋葱。（参考：还没呢。帮我点跟你一样的，不要洋葱。）
- 72.43：De dez em dez minutos. Paga na hora, custa quatro e cinquenta. → 每十分钟一次。当场付款，价格是四点五五十。（参考：十分钟一趟。上车付钱，四块五。）
**pt2zh@subs**
- 49.66：No momento propício dê a Nobu. Discretamente. → 在合适的时机给予Nobu。要低调地。（参考："酒窝"，找个机会 悄悄地交给伸江）
- 49.73：Rice, Rice, Rice. → 米，米，米。（参考：赖斯，赖斯，赖斯）
- 51.76：Sempre termino. E irei sozinho. Não! → 我总是会结束。而且我会独自去。不！（参考：这是我的任务，我得一个人去）
- 52.15：4.500 hectares quando nos casarmos. → 结婚时4,500公顷。（参考：共四千五百公顷松树 等我们结婚后都是我们的了）
- 53.54：Hurley! Em cima... e para baixo! Muito devagar. → 赫莉！往上……再往下！慢慢来。（参考：赫尔利，击掌，下面再来个，太慢啦！）
**pt2zh@subs-adult**
- 42.81：Peitos, peitos, peitos. → 胸部，胸部，胸部。（参考：奶子, 奶子, 奶子）
- 44.72：Vai se foder, sua puta! → 他妈的，去你的吧！（参考：婊子 闭上你的臭嘴）
- 46.06：Congelem essas suas bundas. → 我捏着你的屁股。（参考：然后把你们的屁股给冻成冰块）
- 47.83：Liberte-me! Vá se foder! → 放我走！滚蛋去！（参考：我操你大爷！）
- 47.99：Sim, deveríamos ter uma puta esperando. → 是啊，我们真该有个该死的家伙等着。（参考：击败了？ 是的，我们应该已经有 一个妓女的等待。）
**zh2es@adult**
- 50.42：过来，从你一进门我就想亲你。 → Ven, desde que entraste pensé en besarte.（参考：Ven aquí, quiero besarte desde que entraste por la puerta.）
- 62.25：我想把你从头吃到脚。把腿张开。 → Quiero llevarte de la cabeza a los pies. Abre las piernas.（参考：Quiero comerte entera. Abre las piernas.）
- 63.14：用力操我，我好喜欢。 → Fórmeme con fuerza, me encanta.（参考：Fóllame más fuerte, me encanta.）
- 69.69：先帮我口一会儿，然后我再插进去。 → Ayúdame un rato primero, y luego me meto.（参考：Chúpamela un rato y luego te la meto.）
- 74.8：有点疼，等一下，我们换个姿势。 → Duele un poco, espera, cambiaremos de postura.（参考：Me duele un poco, espera, cambiemos de postura.）
**zh2es@dlg**
- 63.16：只有西班牙文和英文的。两位喝点什么？ → Solo en español e inglés. ¿Qué les apetece tomar, dos personas?（参考：Solo en español e inglés. ¿Qué les traigo de beber?）
- 66.52：那来一份海鲜饭。方便的时候帮我们结一下账。 → Entonces, trae una ración de arroz con mariscos. Cuando tengas tiempo, ayúdanos a pagar la cuenta.（参考：Entonces una paella. Y la cuenta cuando pueda, por favor.）
- 74.62：我很乐意。我七点去接你？ → Con mucho gusto. ¿Voy a recogerte a las siete?（参考：Me encantaría. ¿Paso por ti a las siete?）
- 75.31：好吧，儿子。多穿点，听说要降温。 → Está bien, hijo. Llénavate más ropa; he oído que va a refrescar.（参考：Bueno, hijo. Abrígate, que dicen que va a hacer frío.）
- 77.94：十分钟一趟。上车付钱，一欧元五十分。 → Un viaje cada diez minutos. Paga al subir al autobús; cinco euros y cincuenta monedas.（参考：Cada diez minutos. Se paga al subir, cuesta un euro con cincuenta.）
**zh2es@subs**
- 44.36：我认为是神让我跌破腿 → Creo que Dios me hizo caer por debajo de las piernas.（参考：Dios quería que me rompiera la pierna.）
- 44.43：上哪家的马不中？ 非上日本马！ → ¿A qué casa no le quedan caballos? ¡No son caballos japoneses!（参考：¡Subirse a una yegua japonesa!）
- 46.94：我已经给一些。 → Ya les di algo.（参考：Les he dado alguna clase.）
- 50.09：我真是太多嘴了 请原谅我 → Tengo demasiado hablar; perdóname.（参考：¡Qué indiscreta soy! Le ruego que me perdone.）
- 50.81：吻我一下 亲爱的 → Bésame, querido.（参考：Debo impedirlo. Un beso, amor mío.）
**zh2es@subs-adult**
- 42.01：你的胸部会显得... 超级大 → Tu pecho se verá... super grande（参考：Se te van a poner las tetas enormes.）
- 46.24：原来是你! 我一直想... 和住这间屋子的婊子来上一腿 → ¡Eres tú! Siempre quise... echar un polvo con la puta que vive en esta casa.（参考：Siempre me interesó las putas que vivían en esta casa.）
- 47.77：做假奶子的钱 露西! → ¡Dinero para hacer leche falsa, Lucy!（参考：Quiero el puto dinero por las tetas, Lucy!）
- 49.62：它就象一个普普通通的高潮... → Es como un clímax corriente y moliente...（参考：Es como un orgasmo normal.）
- 49.9："看，那天我们坐在一起，这是他的鸡巴" → Mira, ese día estuvimos juntos; este es su polla.（参考："Oye, me senté al lado de ese sujeto en Cívica. Mira su pene".）
**zh2pt@adult**
- 40.38：先帮我口一会儿，然后我再插进去。 → Ajuda-me só por um momento, depois eu vou inserir.（参考：Me chupa um pouco e depois eu meto em você.）
- 70.7：有，在床头柜里。这样可以吗，还是要再慢一点？ → Tenho, está no aparador de cabeceira. Isso funciona? Ou prefere ser um pouco mais devagar?（参考：Tenho, está no criado-mudo. Assim está bom ou quer mais devagar?）
- 71.95：我好想要，一整天都在想你。 → Eu tanto queria, passo o dia inteiro pensando em você.（参考：Tô com muito tesão, não parei de pensar em você o dia inteiro.）
- 73.09：你都湿透了。喜欢我这样跟你说话吗？ → Você está completamente encharcado. Gosta de eu falar com você assim?（参考：Você está toda molhadinha. Gosta quando eu falo assim?）
- 73.56：你有套吗？不戴套咱们就不做。 → Você tem preservativo? Se não usar preservativo, não vamos fazer.（参考：Você tem camisinha? Sem camisinha a gente não transa.）
**zh2pt@dlg**
- 59.15：那来一份海鲜炖菜。方便的时候帮我们结一下账。 → Então, pegue uma porção de prato de frutos do mar. Quando for conveniente, ajude a finalizar o pagamento para nós.（参考：Então uma moqueca. E a conta quando puder, por favor.）
- 69.92：十分钟一趟。上车付钱，四块五。 → Uma vez a cada dez minutos. Paga ao entrar no ônibus, quatro e meia.（参考：De dez em dez minutos. Paga na hora, custa quatro e cinquenta.）
- 70.5：乘坐LA3582次航班的旅客请注意，本次航班将在21号登机口登机。 → Atenção aos passageiros do voo LA3582: este voo terá embarque no portão de embarque 21.（参考：Senhores passageiros do voo LA três cinco oito dois, o embarque será realizado pelo portão vinte e um.）
- 72.42：行。大概半小时到。 → Tá bom. Deve demorar cerca de meia hora.（参考：Beleza. Chega em meia hora, mais ou menos.）
- 75.01：你可千万别碰那个，还烫着呢。 → Você não deve tocar naquilo, ainda está quente.（参考：Nem pensa em encostar nisso, que ainda está quente.）
**zh2pt@subs**
- 46.92：就狠下杀手 看看戴娜・温特斯 → Atire com brutalidade e veja Dana Winter（参考：Veja Dana Winters.）
- 54.79："酒窝"，找个机会 悄悄地交给伸江 → "Fendas no rosto", encontre uma oportunidade e entregue discretamente para Xingjiang.（参考：No momento propício dê a Nobu. Discretamente.）
- 57.08：赫尔利，击掌，下面再来个，太慢啦！ → Helly, palmas; agora mais um embaixo, tão devagar!（参考：Hurley! Em cima... e para baixo! Muito devagar.）
- 57.16：很糟糕的选择，萨姆，快动手 → É uma escolha terrível, Sam, vamos logo.（参考：Não pensou direito, Sam. E ande rápido.）
- 58.04：你可以给我描述下吗 → Você pode me descrever?（参考：Teria vossa excelência a amabilidade de o descrever para mim?）
**zh2pt@subs-adult**
- 38.33：你个狗娘养的婊子！ → Você, cadela filha de um cuzão!（参考：Sua puta doente!）
- 42.05：我自己擦屁股 我自己擦屁股 → Eu mesmo limpo as minhas responsabilidades, eu mesmo limpo as minhas responsabilidades（参考：Mas eu sei limpar a bunda! Eu sei limpar a bunda!）
- 43.43：奶子, 奶子, 奶子 → Leite, leite, leite（参考：Peitos, peitos, peitos.）
- 44.53：然后把你们的屁股给冻成冰块 → Depois, congela seus traseiros como gelo.（参考：Congelem essas suas bundas.）
- 45.61：年轻的和年老的，冷的和热的——让你的屁股坐在这个阶段。 → Jovens e idosos, frios e quentes — faça seu traseiro ficar nesse estágio.（参考：Jovens e velhas, quentes e frias. Coloquem essas bundas no palco.）
**es2zh**
- 60.69：Se realizaron, durante la noche, entre 150 y 200 copias, a las que actualmente se conoce como las «Copias Dunlap». → 夜间制作了150至200份副本，这些副本目前被称为“邓拉普副本”。（参考：一夜之间印刷了 150 到 200 份，就是现在众所周知的“邓拉普宽边”(Dunlap broadsides) 版。）
- 66.64：En general, pueden darse dos tipos de comportamiento cuando los gerentes comienzan a liderar a sus antiguos compañeros.  → 总体而言，当管理者开始带领其昔日的同事时，可能会出现两种行为模式。在光谱的一端，是试图继续做“那些小伙子”（或姑娘们）之一。（参考：一般来说，当管理者开始领导过去的同事时，会出现两种行为。一种情况是，他们会努力与团队成员保持“亲密关系”。）
- 67.65：La segregación y la recombinación barajan la variación entre uno y otro generación tras generación. → 分离与重组在代际之间影响着变化。（参考：由于分离和重组，变异在每一代的两个库之间来回变动。）
- 67.77：Se ha comparado el despliegue de edificaciones que delimitan el horizonte de Hong Kong con un gráfico de barras luminoso → 已将界定香港地平线的建筑布置与一条亮色柱状图进行了比较，该柱状图由维多利亚港水域的存在得以体现。（参考：构成香港天际线的众多建筑就像是一幅闪闪发光的条形图，在维多利亚港水域的映衬下显得格外醒目。）
- 69.91：En el caso de los Springboks, significó superar una seguidilla de cinco encuentros consecutivos perdidos. → 对于斯普林布克斯队而言，这意味着他们克服了一连五场不胜的连败局面。（参考：跳羚队以五连败收官。）
**pt2zh**
- 57.44：Durante a noite foram feitas em torno de 150 a 200 cópias, agora conhecidas como "ataques Dunlap". → 夜间制作了约150至200份副本，这些副本现在被称为“Dunlap攻击”。（参考：一夜之间印刷了 150 到 200 份，就是现在众所周知的“邓拉普宽边”(Dunlap broadsides) 版。）
- 59.12：Em termos gerais, duas condutas podem aflorar conforme os gerentes começam a liderar seus antigos colegas de trabalho. U → 总体而言，随着管理者开始领导其以前的同事，两种行为可能会显现出来。光谱的一端试图保持作为“这群人中的一员”（或姑娘们）的状态。（参考：一般来说，当管理者开始领导过去的同事时，会出现两种行为。一种情况是，他们会努力与团队成员保持“亲密关系”。）
- 60.49：Lakkha Singh também apresentou o chhappan bhog bhajan. O cantor Raju Khandelwal estava acompanhando-o. → 拉克哈·辛格还献上了查潘博格拜赞。歌手拉朱·坎德尔瓦尔与他一同献唱。（参考：拉卡·辛格 (Lakkha Singh) 还介绍了 chhappan bhog bhajan。歌手 Raju Khandelwal 陪同他身边。）
- 60.65：O Mosassauro foi o predador alfa de sua era, portanto, a única coisa que ele temia eram outros Mosassauros. → 莫萨索罗是他那个时代的阿尔法捕食者，因此，他唯一害怕的只有其他莫萨索罗。（参考：沧龙是那个时代的顶级掠食者，除了同类它什么都不怕。）
- 63.34：O desfile de prédios que formam o horizonte de Hong Kong já foi comparado a um gráfico de barras cintilante que se faz v → 构成香港地平线的建筑群游行，已被比作一道闪烁的柱状图，其显现得益于维多利亚港的水面。（参考：构成香港天际线的众多建筑就像是一幅闪闪发光的条形图，在维多利亚港水域的映衬下显得格外醒目。）
**zh2es**
- 63.75：由于分离和重组，变异在每一代的两个库之间来回变动。 → Debido a la separación y reensamblaje, las variaciones se desplazan de un repositorio a otro en cada generación.（参考：La segregación y la recombinación barajan la variación entre uno y otro generación tras generación.）
- 67.41：因此，这种格式的宽高比（除以 12 得到最简单的整数比）便是 3:2。 → Por lo tanto, la relación de aspecto de este formato (dividida por 12 da la proporción entera más simple) es 3:2.（参考：Por ello se dice que la relación dimensional de este formato (dividir por doce a fin de calcular la razón de números ent）
- 70.05：跳羚队以五连败收官。 → El equipo de springboks cerró la temporada con cinco derrotas consecutivas.（参考：En el caso de los Springboks, significó superar una seguidilla de cinco encuentros consecutivos perdidos.）
- 71.01：一夜之间印刷了 150 到 200 份，就是现在众所周知的“邓拉普宽边”(Dunlap broadsides) 版。 → Se imprimieron 150 a 200 ejemplares en una sola noche, es decir, la versión conocida hoy como "Dunlap broadsides".（参考：Se realizaron, durante la noche, entre 150 y 200 copias, a las que actualmente se conoce como las «Copias Dunlap».）
- 72.24：除去表示您的“Sie”之外的所有名词都应以大写字母开头，即使在句子中间也应如此。 → Todos los sustantivos que no sean "Sie" de usted deben comenzar con mayúscula, incluso en medio de la oración.（参考：Todos los sustantivos, así como el vocablo Sie para significar 'usted', llevan siempre su letra inicial mayúscula, aunqu）
**zh2pt**
- 65.07：两位摄影师其后顶替一位需要上洗手间的老妇。门多萨则被击毙。 → Os dois fotógrafos, em seguida, substituíram uma idosa que precisava ir ao banheiro. Domosa foi morto.（参考：Depois, os fotógrafos depois tomaram o lugar de uma senhora de idade que precisou ir ao toalete. Mendoza foi abatido a t）
- 72.53：中局击球手萨钦·坦杜尔卡和拉胡尔·德拉维德表现出色，搭档取得了 100 跑的成绩。 → O jogador de golfe no meio de jogo, Sachin Tendulkar e Rahul Dravid, se destacaram, e o par alcançou a marca de 100 corr（参考：Os batedores da ordem média, Sachin Tendulkar e Rahul Dravid, tiveram um bom desempenho e fizeram uma parceria de cem co）
- 72.88：这里几乎都是沙滩，游泳很安全，大部分地方都有新西兰圣诞树的树荫。 → Aqui quase tudo é praia; nadar é seguro, e em grande parte do local há sombra das árvores de Natal da Nova Zelândia.（参考：Elas são quase todas praias arenosas com nado seguro, e muitas têm sombras provenientes das árvores pohutukawa.）
- 72.95：他把谣言称为“政治碎碎念和愚蠢行为”。 → Ele chamou as boatarias de "bobagens políticas e atitudes tolas".（参考：Ele se referiu aos rumores como sendo "politicagem e bobagem"）
- 73.28：由于分离和重组，变异在每一代的两个库之间来回变动。 → Devido à separação e recombinação, as variações se movem de um banco para o outro entre as duas gerações.（参考：A segregação e a recombinação misturam a variação entre as duas bases com cada geração.）
</details>

工作流运行：云端运行 52451812420（提交 7c7bbd6）
