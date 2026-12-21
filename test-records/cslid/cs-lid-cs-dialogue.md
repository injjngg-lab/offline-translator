# 中英夹杂在“中文 + 英语”自动模式下的语种判断（CS-Dialogue 测试集，SenseVoice + App pick_lang）

每格 = 判成中文的比例 %（句数）· SenseVoice 混合错误率 %（汉字按字、英文按词）。
zh = 只有中文，mix = 中文为主夹英文词（重点），en = 英文为主（判成英语才对），short = 两个字/词以内的应答（嗯、哦、对、OK）。

| 类别 | clean | phone | noisy |
|---|---|---|---|
| zh | 99.6（238）· 4.5 | 95.0（238）· 11.2 | 91.2（238）· 22.2 |
| mix | 92.9（154）· 8.8 | 85.1（154）· 15.2 | 73.4（154）· 27.2 |
| en | 0.8（119）· 13.9 | 4.2（119）· 22.7 | 5.0（119）· 29.9 |
| short | 53.9（89）· 38.4 | 20.2（89）· 152.7 | 28.1（89）· 96.4 |

## 中文为主却判成英语的例子（clean / phone）

- [clean] 波黑吧。玻玻利维亚和黑黑是黑海吗？I don't know the exactly name. → <|en|> 波利维和 he he是黑吗？I don't know exactly name.
- [phone] Oh I get it I get it. 你是那种干干那种探店的。你你有。 → <|en|> 어 I get I get你 순那干 get那种太한다又.
- [phone] <FIL/>，it's about like a ** those warmth，然后我当时就非常的震惊， it's really ** surprising，嗯，我就我就惊呆了，因为当时嗯 I just have a few warmth，就只有几条，但是后来他就成了几百条，然后我就嗯不知道拿它干什么，然后我就出去 sell them ，就是 on the street I sell to the strangers，我希望有人可以买下他们，然后我觉得这个就是我一个 memory about my childhood，我觉得非常有<FIL/>非常 meaningful ，然后你可以 share 一下你的就是<FIL/>我我再问一下就是童年的事情，嗯，我们已经 talk a lot。 → <|en|> It's about like hundreds those worms.然后我当时就非常的震惊s really surprising.我就我就惊呆了。因为当时I just have a few worms就只有几条，但是后来他就成了几百条，然后我就不知道拿他干什么，然后我就出去 sell them就是 on the streetI sell to the strangers我希望有人可以买下他们然后我觉得这个就是我一个 memory about my childhood我就非常有非常 meaningful.然后你可以 share一下你的就是我我再问一下，就是童年的事情，我们已经t a lot.
- [phone] <FIL/> 一些人确实说很多的中 <FIL/> 节目里的一些中国歌手的表现。不尽如人意。Is a little bit worse than singers from the other countries。所以我们也确实 <FIL/> 希望中国的歌手也能够提高他们的歌唱的 singer abilities and singer skills。 → <|en|> 一些人确实说，很多的中节目里的一些中国歌手的表现不尽如人意， is a little bit worse than singerners from the other countries。所以我们也确实希望中国的歌手也能够提高他们的歌唱的 singer abilities and skills。.
- [phone] Yes. 我觉得他的脸上经常会有一种，uh you know, sad faith and <FIL/> loose. → <|en|> 我觉得他的脸上经常会有一种 sad face and of loose relax profile.
- [phone] 就旅游自驾开车停，take care。 → <|en|> Do do you pet take care.
- [phone] <FIL/> We have a gym <FIL/> our company have a gym too，但是我们的健身房会在办公地点外面，所以也不是特别近，我一般还是会选择到家附近的健身房健身。 <FIL/> There are three or four jeans near my house so <FIL/> 我可以回家之后去附近的健身房，走路过去就可以。 → <|en|> We have a gym our company have a gym too.但是我们的健身房会在发货地点外面，所以也不是特别近。我一般还是会去一个到家附近的健身房健身there are three or four gym near，然我可以回家之后去附近的健身房走路过去就可以.
- [phone] 是那个空灵鼓吗？It's like <FIL/> a music instrument called 空灵鼓。 → <|en|> 是那个 King, is like an called Kling.
- [clean] yes， yes ，你去过那儿吗？ → <|en|> y, yes,你去过那儿吗？
- [phone] yes， yes ，你去过那儿吗？ → <|en|> Yes, yes. she go there.
- [phone] 所以说 sport 从古至今是一项 <SPK/> 。 → <|en|> few.
- [phone] Yes，我们会我们关系还比较好。 → <|en|> Yes,我们关系还比较好.
- [clean] Yeah。Yes， I just appreciate。I just appreciate his yeah action in the soccer feat 就是我比较欣赏他在球场上的表现，但我对他个人的什么 mental 就是品德上可能不会太在意，对，不会太在意。 → <|en|> Yeah, yes, I just appreciate I just appreciate his action in the soccer feet.就是我比较欣赏他在球场上的表现。但我对他个人的什么 mental就是品德上可能不会太在意对不会太在意.
- [phone] Yeah。Yes， I just appreciate。I just appreciate his yeah action in the soccer feat 就是我比较欣赏他在球场上的表现，但我对他个人的什么 mental 就是品德上可能不会太在意，对，不会太在意。 → <|en|> Yeah, yes, I just appreciate I just appreciate his action in the soccer.场但我 mental品德上太在意太在意.
- [phone] 对，帮他们 get photos 演，然后他们就。 → <|en|> ，帮他 get photos. Yeah,然后.
- [phone] 哦，那你非常 excellent 哦。 → <|en|> Wow, let is非 excellent.
- [phone] 对对，现在有这些新的 technology 呀，然后有很多一些非常 delicate designs。 You know help you to a like just like for example like 很小那种东西，就比如说一个背在背上，然后帮助你拿你的手机的这么一个东西。它既可以帮助你记录你的运动 O K， 然后同时你不用 you know carry your phone everywhere, you know, while you maybe hiking running, you know in the wall。 → <|en|> 对对，现在有一些新的 technology啊，然后有很多一些非常 delicate designs help you just say example很小那种东西，就比如说一个背在背上，然后助你把你的手这一个东西既可助你记录你的运动O然后同时你不用 carry everywhere while you hiking or running in the world.
- [clean] 温和，嗯，okay ，um，温和我。 → <|en|> Wen he okay.
- [clean] You have ** sister 你有兄弟姐妹吗？ → <|en|> You have sister有兄弟姐妹吗？
- [phone] You have ** sister 你有兄弟姐妹吗？ → <|en|> You have a sister your兄姐妹.

## SenseVoice 标签分布（clean）

en:<|en|> 118, en:<|yue|> 1, mix:<|en|> 11, mix:<|zh|> 143, short:<|en|> 41, short:<|ko|> 1, short:<|yue|> 16, short:<|zh|> 31, zh:<|en|> 1, zh:<|zh|> 237
