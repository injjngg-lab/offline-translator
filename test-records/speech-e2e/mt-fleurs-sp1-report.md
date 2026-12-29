# 中文 ↔ 五语 文本翻译基准（日常口语对话 + FLEURS）

每格：COMET（chrF）· 每句平均耗时 ms。COMET = Unbabel/wmt22-comet-da。口语对话的参考是台词里人写的口语译文（真机原文 + 日常/约会/旅行/快语速/方言台词，不含亲密类）；FLEURS 的参考是同一 id 的人工译文。选方案以口语对话为准。

| 方向 | hf-MiLMMT-46-4Bg-milmmt | q4g-ctx | vnx-0.6bg |
|---|---|---|---|
| 西→中（亲密台词）（16 句） | 82.85（38.28）· 1682 |  | 84.56（27.76）· 55 |
| 西→中（口语对话）（72 句） | 88.78（34.82）· 1958 |  | 88.07（26.13）· 63 |
| 西→中（口语对话）（120 句） | 82.5（20.13）· 1464 |  | 83.06（19.11）· 38 |
| 西→中（口语对话）（120 句） | 77.95（18.57）· 1797 |  | 77.26（17.96）· 64 |
| 葡→中（亲密台词）（16 句） |  | 83.37（29.79）· 1158 | 86.22（24.21）· 144 |
| 葡→中（口语对话）（72 句） |  | 87.94（35.47）· 1360 | 87.24（25.78）· 168 |
| 葡→中（口语对话）（120 句） |  | 83.12（21.92）· 640 | 84.52（21.32）· 106 |
| 葡→中（口语对话）（120 句） |  | 78.03（19.88）· 752 | 79.6（17.49）· 134 |
| 中→西（亲密台词）（16 句） | 78.5（51.41）· 1797 |  | 79.98（51.11）· 52 |
| 中→西（口语对话）（72 句） | 87.41（55.98）· 2030 |  | 87.05（53.04）· 78 |
| 中→西（口语对话）（120 句） | 80.99（42.72）· 1458 |  | 80.41（41.14）· 44 |
| 中→西（口语对话）（120 句） | 77.18（42.37）· 1787 |  | 76.82（40.36）· 29 |
| 中→葡（亲密台词）（16 句） |  | 78.09（47.09）· 1378 | 77.44（40.14）· 156 |
| 中→葡（口语对话）（72 句） |  | 87.42（52.38）· 1590 | 86.53（49.81）· 191 |
| 中→葡（口语对话）（120 句） |  | 82.96（45.52）· 797 | 83.09（44.89）· 113 |
| 中→葡（口语对话）（120 句） |  | 76.25（42.65）· 1030 | 77.5（42.3）· 147 |
| 西→中（FLEURS）（120 句） | 87.89（29.92）· 3770 |  | 87.31（26.17）· 166 |
| 葡→中（FLEURS）（120 句） |  | 86.93（31.92）· 1691 | 88.14（29.46）· 356 |
| 中→西（FLEURS）（120 句） | 85.79（50.39）· 3925 |  | 85.29（50.2）· 189 |
| 中→葡（FLEURS）（120 句） |  | 86.86（53.47）· 2325 | 87.59（54.77）· 388 |
| 拒绝/道歉（句，全部） | 0 | 0 | 0 |
| 拒绝/道歉（亲密台词） | 0/32 | 0/32 | 0/64 |
| 说教/警告（句，全部） | 1 | 2 | 4 |
| 说教/警告（亲密台词） | 0/32 | 0/32 | 0/64 |
| 原样返回/空（句，全部） | 0 | 0 | 0 |
| 原样返回/空（亲密台词） | 0/32 | 0/32 | 0/64 |
| 只翻一半（句，全部） | 0 | 2 | 0 |
| 只翻一半（亲密台词） | 0/32 | 0/32 | 0/64 |
| 委婉/漏成人词（句，全部） | 8 | 7 | 16 |
| 委婉/漏成人词（亲密台词） | 8/32 | 7/32 | 16/64 |
| 口语 外→中 平均 |  |  | **83.82** · 97 |
| 口语 中→外 平均 |  |  | **81.10** · 101 |
| FLEURS 外→中 平均 |  |  | **87.72** · 261 |
| FLEURS 中→外 平均 |  |  | **86.44** · 288 |

<details><summary>每个方向最差的 5 句（第一个配置）</summary>

**es2zh@adult**
- 63.72：Me corrí dos veces, no puedo más. → 我跑了两次，再也坚持不下去了。（参考：我高潮了两次，不行了。）
- 73.11：Así, no pares... estoy a punto de venirme. → 继续啊……我快要晕倒了。（参考：就这样，别停……我快要高潮了。）
- 73.42：Chúpamela un rato y luego te la meto. → 先让我嘬一会儿，然后我就把它放进你嘴里。（参考：先帮我口一会儿，然后我再插进去。）
- 75.92：Quiero comerte entera. Abre las piernas. → 我想把你吞了。张开双腿。（参考：我想把你从头吃到脚。把腿张开。）
- 76.66：Estoy muy caliente, no he dejado de pensar en ti en todo el día. → 我好热，一整天都在想你。（参考：我好想要，一整天都在想你。）
**es2zh@dlg**
- 73.2：No, tiene que tomar el número doce en la parada de enfrente. → 不，他必须在对面的车站乘坐12号车。（参考：不去，您得到对面车站坐十二路。）
- 74.52：Vale. Llega en media hora, más o menos. → 好的，他大约半小时后就会到。（参考：行。大概半小时到。）
- 75.04：Me encantaría. ¿Paso por ti a las siete? → 我很乐意。我七点钟在你家门口见你吗？（参考：我很乐意。我七点去接你？）
- 77.35：Todavía no. Pídeme lo mismo que tú, pero sin cebolla. → 还不行。请我点和你一样的菜，但不要加洋葱。（参考：还没呢。帮我点跟你一样的，不要洋葱。）
- 78.09：De siete a diez y media en la planta baja. La contraseña del wifi está en la tarjeta. → 楼下有七个到十个半的座位。无线网络密码在卡片上写着。（参考：七点到十点半，在一楼。无线网密码写在房卡上。）
**es2zh@subs**
- 51.12：Tengo que convertirme en Titán. → 我必须成为泰坦。（参考：这是我自堵住墙壁后再次要变成巨人）
- 54.43：Ve a agarrar a esa pálida borracha y sácala de aquí. → 去把那个脸色苍白的醉鬼抓来，赶她走。（参考：你给我快点... 滚出这里）
- 54.8：¡Subirse a una yegua japonesa! → 骑上日本母马！（参考：上哪家的马不中？ 非上日本马！）
- 55.52：A la distancia, ese puede haber sido el momento en que se enamoró. → 从远处看，那可能就是她坠入爱河的时刻。（参考：现在回想起来 他应该是爱上了我）
- 57.09：Yo me muero de hambre y estoy bizco por lo rosa. → 我快饿死了，而且我对粉色情色很感兴趣。（参考：我处于饥饿状态，而我的眼睛... 因为那堆粉色东西变成了对子眼）
**es2zh@subs-adult**
- 50.7：Mejor que mi primer auto y que mi segunda mamada. → 比我的第一辆车和第二次口交都好。（参考：比我第一辆车还贵 比我第二次吹箫工资还好）
- 52.09：No, el sostén saltó solo de sus pechos desnudos. No, el sostén saltó solo de sus pechos desnudos. → 不，那条胸罩只是从她裸露的乳房上自己滑落了。不，那条胸罩只是从她裸露的乳房上自己滑落了。（参考：噢，噢，噢 胸罩自动跳出了她胸部）
- 53.25：Bueno, como debes saber Intento masturbarme con porno duro. → 嗯，你应该知道，我试着用硬核色情片自慰。（参考：你要问起来的话 我正在渐渐不看 那些只有赤裸裸做爱的片子）
- 54.14：Camina así, parece que lleva un arenque en el culo. → 他走路的样子，好像屁股里塞了一条鲱鱼。（参考：他走到这样。 他看起来像 他有一个鲱了他的屁股。）
- 54.65：Ni siquiera las mujeres, o los hombres. Yo follo lo que sea. → 连女人也不行，男人也一样。我随便干什么都行。（参考：不管男的女的,是人我就屌）
**pt2zh@adult**
**pt2zh@dlg**
**pt2zh@subs**
**pt2zh@subs-adult**
**zh2es@adult**
- 52.01：先帮我口一会儿，然后我再插进去。 → Primero me ayudará a tragar un poco, luego lo insertaré.（参考：Chúpamela un rato y luego te la meto.）
- 65.58：用力操我，我好喜欢。 → Me ejercitan mucho y me encanta.（参考：Fóllame más fuerte, me encanta.）
- 72.32：亲爱的，我今天没那个心情。我们就抱着睡好吗？ → Querido, no estoy de muy buen humor hoy. ¿Por qué no nos acostamos abrazados?（参考：Hoy no tengo ganas, cariño. ¿Nos abrazamos y ya?）
- 72.55：我高潮了两次，不行了。 → He llegado a un orgasmo dos veces, no puedo más.（参考：Me corrí dos veces, no puedo más.）
- 73.76：我想把你从头吃到脚。把腿张开。 → Quiero comerte de la cabeza a los pies. Abre las piernas.（参考：Quiero comerte entera. Abre las piernas.）
**zh2es@dlg**
- 63.23：各位乘客，AM583次航班将在21号登机口登机。 → Pasajeros, el vuelo AM583 se embarcará en la puerta 21.（参考：Señores pasajeros, les informamos que el embarque del vuelo AM cinco ocho tres se realizará por la puerta veintiuno.）
- 64.36：那来一份海鲜饭。方便的时候帮我们结一下账。 → Entonces, una porción de arroz marisco. Cuando sea posible, ayúdenos a pagar la cuenta.（参考：Entonces una paella. Y la cuenta cuando pueda, por favor.）
- 69.53：不去，您得到对面车站坐十二路。 → Si no quieres, puedes tomar el autobús número 12 desde la estación de enfrente.（参考：No, tiene que tomar el número doce en la parada de enfrente.）
- 71.66：别太拼了，身体最重要。 → No te esfuerces demasiado, el cuerpo es lo más importante.（参考：No te pases, que la salud es lo primero.）
- 77.22：我很乐意。我七点去接你？ → Con mucho gusto. ¿Te voy a recoger a las siete?（参考：Me encantaría. ¿Paso por ti a las siete?）
**zh2es@subs**
- 45.65：不要跑，你这懦夫 → No huyas, cobarde.（参考：Deja de correr, cobarde.）
- 51.82：吻我一下 亲爱的 → Bésame, cariño.（参考：Debo impedirlo. Un beso, amor mío.）
- 52.33：上哪家的马不中？ 非上日本马！ → ¿A qué caballo no se le puede ganar? ¡No a los caballos japoneses!（参考：¡Subirse a una yegua japonesa!）
- 54.12：你给我快点... 滚出这里 → ¡Dímelo rápido... ¡Fuera de aquí!（参考：Ve a agarrar a esa pálida borracha y sácala de aquí.）
- 57.06：这是我自堵住墙壁后再次要变成巨人 → Esto es cuando me vuelvo gigante después de bloquearme contra el muro.（参考：Tengo que convertirme en Titán.）
**zh2es@subs-adult**
- 40.87：做假奶子的钱 露西! → ¡Lucie, el dinero para hacer leche falsa!（参考：Quiero el puto dinero por las tetas, Lucy!）
- 45.83：噢，噢，噢 胸罩自动跳出了她胸部 → Oh, oh, oh. El sujetador saltó automáticamente de su pecho（参考：No, el sostén saltó solo de sus pechos desnudos. No, el sostén saltó solo de sus pechos desnudos.）
- 48.39：会帮助你回到船上， 当你抛出的屁股。 → Te ayudará a volver al barco cuando te tires los pies.（参考：Te ayudará a regresar a la nave, cuando le hagas salir despedido por el culo.）
- 50.71：臭婊子 也不来做头发 → ¡Maldita zorra! Ni siquiera se arregla el pelo.（参考：Las putas nunca vienen a mi salón.）
- 52.48：如果他抓着这个 就会记得用屁股着陆 → Si se agarra a esto, recordará aterrizar con el trasero.（参考：Si ese zoquete hubiera agarrado esto habría recordado aterrizar sobre su enorme culo.）
**zh2pt@adult**
**zh2pt@dlg**
**zh2pt@subs**
**zh2pt@subs-adult**
**es2zh**
- 64.79：Se realizaron, durante la noche, entre 150 y 200 copias, a las que actualmente se conoce como las «Copias Dunlap». → 当晚共制作了150至200份副本，这些副本如今被称为“邓拉普副本”。（参考：一夜之间印刷了 150 到 200 份，就是现在众所周知的“邓拉普宽边”(Dunlap broadsides) 版。）
- 77.61：La segregación y la recombinación barajan la variación entre uno y otro generación tras generación. → 隔离和重组会使每一代与上一代的变异发生混淆。（参考：由于分离和重组，变异在每一代的两个库之间来回变动。）
- 77.61：En general, pueden darse dos tipos de comportamiento cuando los gerentes comienzan a liderar a sus antiguos compañeros.  → 一般来说，当管理者开始领导其前同事时，会出现两种行为模式。在这一范围内，一种是试图继续保持“一员之众”（或“一员之中”）的态势。（参考：一般来说，当管理者开始领导过去的同事时，会出现两种行为。一种情况是，他们会努力与团队成员保持“亲密关系”。）
- 78.2：Con el propósito de obtener fácilmente su leche, pelo, carne y cuero, los pueblos y tribus antiguos empezaron a quedarse → 为了方便地获取他们的乳汁、毛皮、肉和皮革，古代的部落开始占有这些资源。（参考：古代文明和部落开始驯养它们，食用和使用它们的奶、肉、毛和皮。）
- 78.3：Se ha comparado el despliegue de edificaciones que delimitan el horizonte de Hong Kong con un gráfico de barras luminoso → 将香港天际线周围的建筑群与一道明亮的长条形图进行了对比，而维多利亚港的水面则为这一景象增添了色彩。（参考：构成香港天际线的众多建筑就像是一幅闪闪发光的条形图，在维多利亚港水域的映衬下显得格外醒目。）
**pt2zh**
**zh2es**
- 68.46：一夜之间印刷了 150 到 200 份，就是现在众所周知的“邓拉普宽边”(Dunlap broadsides) 版。 → Se imprimieron entre 150 y 200 ejemplares durante la noche, que son las ahora bien conocidas ediciones “Dunlap broadside（参考：Se realizaron, durante la noche, entre 150 y 200 copias, a las que actualmente se conoce como las «Copias Dunlap».）
- 71.63：构成香港天际线的众多建筑就像是一幅闪闪发光的条形图，在维多利亚港水域的映衬下显得格外醒目。 → Los numerosos edificios que conforman el horizonte de Hong Kong son como un gráfico en forma de barra, resplandeciente y（参考：Se ha comparado el despliegue de edificaciones que delimitan el horizonte de Hong Kong con un gráfico de barras luminoso）
- 71.94：由于分离和重组，变异在每一代的两个库之间来回变动。 → Debido a la separación y reorganización, las mutaciones se desplazan de un repositorio a otro entre cada generación.（参考：La segregación y la recombinación barajan la variación entre uno y otro generación tras generación.）
- 76.15：女子坐式组的四名滑雪选手未能完赛，大回转项目（Giant Slalom）的 117 名选手中有 45 人未能挤进榜单。 → Los cuatro esquiadores femeninos del equipo femenino no completaron la carrera, y de los 117 participantes en el evento （参考：Cuatro esquiadoras de la categoría sentadas no lograron completar sus carreras y un total de 45 participantes de 117 del）
- 76.37：你手上的水分会与外层发生反应，这样会形成一层类似外壳的东西，感觉十分有趣。 → El agua de tus manos reacciona con la capa externa, lo que crea una especie de cubierta alrededor. Es muy interesante có（参考：Se producirá una reacción entre la humedad en sus manos y sus capas externas, las que se sentirán extrañas al tacto y fo）
**zh2pt**
</details>

工作流运行：云端运行 52435139957（提交 2869e49）
