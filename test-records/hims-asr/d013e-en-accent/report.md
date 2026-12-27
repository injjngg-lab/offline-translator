# 英语识别按口音分栏（D-013E，12-25）

EdAcc 测试集 350 句＋验证集 900 句（真人视频闲聊），Svarah 印度口音 200 句，尼日利亚口音 120 句；安静和嘈杂各一遍，切段按 App 的说话检测。
voxnexus-en＝安静时用的小模型；cohere2nano-en-cap＝吵时“更快”选项。默认的大号 Cohere 2B 见文末。

## 按口音大类（只算 EdAcc）
```
cohere2nano-en-cap clean   Chinese 64 错21.4 漏7.7
cohere2nano-en-cap clean   Indonesian 24 错16.0 漏10.0
cohere2nano-en-cap clean   Indonesian English 38 错32.6 漏17.8
cohere2nano-en-cap clean   Japanese 35 错27.4 漏12.7
cohere2nano-en-cap clean   Mainstream US English 59 错20.0 漏11.6
cohere2nano-en-cap clean   Vietnamese 58 错37.8 漏17.3
cohere2nano-en-cap clean 1母语 254 错16.5 漏7.6
cohere2nano-en-cap clean 2东亚东南亚 219 错28.0 漏13.0
cohere2nano-en-cap clean 3印非牙买加 193 错20.7 漏10.7
cohere2nano-en-cap clean 4欧洲拉美 584 错20.1 漏9.9
cohere2nano-en-cap noisy   Chinese 64 错54.7 漏15.5
cohere2nano-en-cap noisy   Indonesian 24 错38.5 漏11.9
cohere2nano-en-cap noisy   Indonesian English 38 错69.6 漏20.3
cohere2nano-en-cap noisy   Japanese 35 错59.0 漏20.6
cohere2nano-en-cap noisy   Mainstream US English 59 错42.0 漏16.0
cohere2nano-en-cap noisy   Vietnamese 58 错65.0 漏16.8
cohere2nano-en-cap noisy 1母语 254 错45.4 漏12.7
cohere2nano-en-cap noisy 2东亚东南亚 219 错58.2 漏16.8
cohere2nano-en-cap noisy 3印非牙买加 193 错49.7 漏16.8
cohere2nano-en-cap noisy 4欧洲拉美 584 错46.3 漏15.9
voxnexus-en clean   Chinese 64 错24.1 漏12.6
voxnexus-en clean   Indonesian 24 错16.0 漏10.6
voxnexus-en clean   Indonesian English 38 错39.3 漏26.8
voxnexus-en clean   Japanese 35 错26.6 漏16.0
voxnexus-en clean   Mainstream US English 59 错20.5 漏13.1
voxnexus-en clean   Vietnamese 58 错40.0 漏19.7
voxnexus-en clean 1母语 254 错18.8 漏9.8
voxnexus-en clean 2东亚东南亚 219 错30.2 漏17.0
voxnexus-en clean 3印非牙买加 193 错22.2 漏13.1
voxnexus-en clean 4欧洲拉美 584 错21.6 漏11.4
voxnexus-en noisy   Chinese 64 错62.6 漏45.8
voxnexus-en noisy   Indonesian 24 错41.1 漏26.6
voxnexus-en noisy   Indonesian English 38 错71.2 漏52.0
voxnexus-en noisy   Japanese 35 错62.8 漏44.9
voxnexus-en noisy   Mainstream US English 59 错49.2 漏35.0
voxnexus-en noisy   Vietnamese 58 错69.4 漏44.0
voxnexus-en noisy 1母语 254 错51.7 漏36.2
voxnexus-en noisy 2东亚东南亚 219 错62.8 漏43.3
voxnexus-en noisy 3印非牙买加 193 错54.1 漏38.5
voxnexus-en noisy 4欧洲拉美 584 错55.0 漏38.6
```

## 各口音明细（clean）

| 语言 | 模型 | 口音 | 句数 | 错误率 % | 中位 % | 备注 |
|---|---|---|---|---|---|---|
| en | cohere2nano-en-cap | Vietnamese | 58 | 38.2 | 32.7 | 句数少 |
| en | cohere2nano-en-cap | Romanian | 24 | 33.7 | 17.6 | 句数少 |
| en | cohere2nano-en-cap | Indonesian English | 38 | 32.6 | 33.3 | 句数少 |
| en | cohere2nano-en-cap | Japanese | 35 | 27.8 | 26.7 | 句数少 |
| en | cohere2nano-en-cap | European | 38 | 27.0 | 16.5 | 句数少 |
| en | cohere2nano-en-cap | French | 50 | 26.2 | 19.7 | 句数少 |
| en | cohere2nano-en-cap | Catalan | 36 | 25.1 | 27.9 | 句数少 |
| en | cohere2nano-en-cap | Ghanain English | 18 | 23.8 | 23.6 | 句数少 |
| en | cohere2nano-en-cap | Eastern European | 40 | 22.7 | 25.0 | 句数少 |
| en | cohere2nano-en-cap | Jamaican English | 63 | 22.4 | 20.8 | 句数少 |
| en | cohere2nano-en-cap | Dutch | 38 | 22.4 | 20.9 | 句数少 |
| en | cohere2nano-en-cap | Chinese | 64 | 21.3 | 18.4 | 句数少 |
| en | cohere2nano-en-cap | Southern British English | 59 | 20.8 | 14.0 | 句数少 |
| en | cohere2nano-en-cap | Nigerian English | 144 | 20.6 | 10.0 |  |
| en | cohere2nano-en-cap | Bulgarian | 33 | 20.2 | 20.0 | 句数少 |
| en | cohere2nano-en-cap | Mainstream US English | 59 | 20.1 | 18.2 | 句数少 |
| en | cohere2nano-en-cap | Don't know | 39 | 18.6 | 20.0 | 句数少 |
| en | cohere2nano-en-cap | Spanish | 60 | 18.6 | 18.2 | 句数少 |
| en | cohere2nano-en-cap | South African English | 38 | 18.0 | 12.2 | 句数少 |
| en | cohere2nano-en-cap | Egyptian | 37 | 17.2 | 15.7 | 句数少 |
| en | cohere2nano-en-cap | Italian | 29 | 16.1 | 14.6 | 句数少 |
| en | cohere2nano-en-cap | Brazilian | 30 | 16.0 | 15.7 | 句数少 |
| en | cohere2nano-en-cap | Indonesian | 24 | 15.9 | 15.8 | 句数少 |
| en | cohere2nano-en-cap | Kenyan English | 24 | 15.8 | 13.7 | 句数少 |
| en | cohere2nano-en-cap | Latin American | 61 | 15.6 | 13.3 | 句数少 |
| en | cohere2nano-en-cap | Latin | 32 | 14.8 | 15.9 | 句数少 |
| en | cohere2nano-en-cap | German | 37 | 13.2 | 11.8 | 句数少 |
| en | cohere2nano-en-cap | Indian English | 264 | 12.8 | 7.7 |  |
| en | cohere2nano-en-cap | Irish English | 62 | 12.5 | 10.6 | 句数少 |
| en | cohere2nano-en-cap | Scottish English | 36 | 11.7 | 11.3 | 句数少 |
| en | voxnexus-en | Vietnamese | 58 | 40.4 | 33.3 | 句数少 |
| en | voxnexus-en | Indonesian English | 38 | 39.4 | 36.0 | 句数少 |
| en | voxnexus-en | Romanian | 24 | 38.1 | 18.8 | 句数少 |
| en | voxnexus-en | European | 38 | 30.1 | 20.7 | 句数少 |
| en | voxnexus-en | Dutch | 38 | 28.0 | 25.4 | 句数少 |
| en | voxnexus-en | Japanese | 35 | 26.9 | 28.6 | 句数少 |
| en | voxnexus-en | Catalan | 36 | 26.6 | 33.7 | 句数少 |
| en | voxnexus-en | French | 50 | 26.3 | 21.4 | 句数少 |
| en | voxnexus-en | Bulgarian | 33 | 26.1 | 25.0 | 句数少 |
| en | voxnexus-en | Jamaican English | 63 | 26.0 | 25.0 | 句数少 |
| en | voxnexus-en | Chinese | 64 | 24.1 | 22.6 | 句数少 |
| en | voxnexus-en | Southern British English | 59 | 23.7 | 16.7 | 句数少 |
| en | voxnexus-en | Ghanain English | 18 | 23.2 | 25.0 | 句数少 |
| en | voxnexus-en | Nigerian English | 144 | 22.4 | 15.5 |  |
| en | voxnexus-en | Spanish | 60 | 21.3 | 21.6 | 句数少 |
| en | voxnexus-en | Brazilian | 30 | 20.5 | 15.9 | 句数少 |
| en | voxnexus-en | Mainstream US English | 59 | 20.4 | 17.2 | 句数少 |
| en | voxnexus-en | Eastern European | 40 | 19.9 | 23.8 | 句数少 |
| en | voxnexus-en | Egyptian | 37 | 18.4 | 16.7 | 句数少 |
| en | voxnexus-en | South African English | 38 | 18.3 | 16.7 | 句数少 |
| en | voxnexus-en | Latin | 32 | 18.0 | 16.5 | 句数少 |
| en | voxnexus-en | Don't know | 39 | 17.3 | 12.5 | 句数少 |
| en | voxnexus-en | Kenyan English | 24 | 17.3 | 19.5 | 句数少 |
| en | voxnexus-en | Latin American | 61 | 17.2 | 16.7 | 句数少 |
| en | voxnexus-en | Indian English | 264 | 17.0 | 11.9 |  |
| en | voxnexus-en | Irish English | 62 | 16.6 | 14.2 | 句数少 |
| en | voxnexus-en | Indonesian | 24 | 16.0 | 16.3 | 句数少 |
| en | voxnexus-en | Italian | 29 | 15.5 | 15.4 | 句数少 |
| en | voxnexus-en | Scottish English | 36 | 13.5 | 15.5 | 句数少 |
| en | voxnexus-en | German | 37 | 10.1 | 10.0 | 句数少 |

## 各口音明细（noisy）

| 语言 | 模型 | 口音 | 句数 | 错误率 % | 中位 % | 备注 |
|---|---|---|---|---|---|---|
| en | cohere2nano-en-cap | Indonesian English | 38 | 70.1 | 72.1 | 句数少 |
| en | cohere2nano-en-cap | Vietnamese | 58 | 65.3 | 54.7 | 句数少 |
| en | cohere2nano-en-cap | Bulgarian | 33 | 65.0 | 87.5 | 句数少 |
| en | cohere2nano-en-cap | Romanian | 24 | 64.2 | 55.6 | 句数少 |
| en | cohere2nano-en-cap | Catalan | 36 | 61.3 | 73.9 | 句数少 |
| en | cohere2nano-en-cap | Japanese | 35 | 59.1 | 57.1 | 句数少 |
| en | cohere2nano-en-cap | European | 38 | 57.2 | 53.6 | 句数少 |
| en | cohere2nano-en-cap | Chinese | 64 | 54.8 | 44.7 | 句数少 |
| en | cohere2nano-en-cap | Jamaican English | 63 | 54.6 | 58.3 | 句数少 |
| en | cohere2nano-en-cap | Scottish English | 36 | 53.8 | 46.2 | 句数少 |
| en | cohere2nano-en-cap | Eastern European | 40 | 51.8 | 50.0 | 句数少 |
| en | cohere2nano-en-cap | Southern British English | 59 | 51.5 | 51.6 | 句数少 |
| en | cohere2nano-en-cap | Kenyan English | 24 | 50.6 | 49.6 | 句数少 |
| en | cohere2nano-en-cap | French | 50 | 48.4 | 35.4 | 句数少 |
| en | cohere2nano-en-cap | Don't know | 39 | 48.1 | 40.0 | 句数少 |
| en | cohere2nano-en-cap | Nigerian English | 144 | 48.1 | 37.2 |  |
| en | cohere2nano-en-cap | Italian | 29 | 47.8 | 50.0 | 句数少 |
| en | cohere2nano-en-cap | Brazilian | 30 | 47.7 | 29.9 | 句数少 |
| en | cohere2nano-en-cap | Spanish | 60 | 46.8 | 56.0 | 句数少 |
| en | cohere2nano-en-cap | South African English | 38 | 42.2 | 45.3 | 句数少 |
| en | cohere2nano-en-cap | Latin American | 61 | 42.0 | 37.5 | 句数少 |
| en | cohere2nano-en-cap | Mainstream US English | 59 | 41.7 | 42.9 | 句数少 |
| en | cohere2nano-en-cap | Dutch | 38 | 41.0 | 36.8 | 句数少 |
| en | cohere2nano-en-cap | Latin | 32 | 40.4 | 30.6 | 句数少 |
| en | cohere2nano-en-cap | Irish English | 62 | 39.7 | 35.5 | 句数少 |
| en | cohere2nano-en-cap | Indonesian | 24 | 38.7 | 25.0 | 句数少 |
| en | cohere2nano-en-cap | Indian English | 264 | 37.2 | 25.0 |  |
| en | cohere2nano-en-cap | Ghanain English | 18 | 35.2 | 46.8 | 句数少 |
| en | cohere2nano-en-cap | German | 37 | 31.2 | 44.4 | 句数少 |
| en | cohere2nano-en-cap | Egyptian | 37 | 29.8 | 33.3 | 句数少 |
| en | voxnexus-en | Romanian | 24 | 74.9 | 67.0 | 句数少 |
| en | voxnexus-en | Bulgarian | 33 | 74.9 | 93.8 | 句数少 |
| en | voxnexus-en | Indonesian English | 38 | 71.4 | 76.0 | 句数少 |
| en | voxnexus-en | Vietnamese | 58 | 69.8 | 63.2 | 句数少 |
| en | voxnexus-en | Catalan | 36 | 67.1 | 75.0 | 句数少 |
| en | voxnexus-en | Japanese | 35 | 62.8 | 53.8 | 句数少 |
| en | voxnexus-en | Chinese | 64 | 62.6 | 65.0 | 句数少 |
| en | voxnexus-en | European | 38 | 62.4 | 71.4 | 句数少 |
| en | voxnexus-en | Brazilian | 30 | 59.7 | 47.9 | 句数少 |
| en | voxnexus-en | Jamaican English | 63 | 59.3 | 66.7 | 句数少 |
| en | voxnexus-en | Eastern European | 40 | 59.0 | 57.1 | 句数少 |
| en | voxnexus-en | Spanish | 60 | 57.8 | 59.0 | 句数少 |
| en | voxnexus-en | Southern British English | 59 | 57.1 | 50.0 | 句数少 |
| en | voxnexus-en | Kenyan English | 24 | 57.1 | 61.8 | 句数少 |
| en | voxnexus-en | Scottish English | 36 | 56.2 | 65.4 | 句数少 |
| en | voxnexus-en | Don't know | 39 | 55.0 | 50.0 | 句数少 |
| en | voxnexus-en | Italian | 29 | 53.5 | 61.9 | 句数少 |
| en | voxnexus-en | Nigerian English | 144 | 53.3 | 45.3 |  |
| en | voxnexus-en | French | 50 | 53.2 | 45.3 | 句数少 |
| en | voxnexus-en | Dutch | 38 | 52.4 | 53.0 | 句数少 |
| en | voxnexus-en | Latin | 32 | 51.1 | 42.2 | 句数少 |
| en | voxnexus-en | Latin American | 61 | 50.8 | 50.0 | 句数少 |
| en | voxnexus-en | South African English | 38 | 49.3 | 47.6 | 句数少 |
| en | voxnexus-en | Mainstream US English | 59 | 48.8 | 59.7 | 句数少 |
| en | voxnexus-en | Irish English | 62 | 47.4 | 52.3 | 句数少 |
| en | voxnexus-en | Egyptian | 37 | 45.8 | 50.8 | 句数少 |
| en | voxnexus-en | Indian English | 264 | 44.6 | 38.0 |  |
| en | voxnexus-en | Indonesian | 24 | 40.8 | 39.1 | 句数少 |
| en | voxnexus-en | German | 37 | 35.9 | 42.1 | 句数少 |
| en | voxnexus-en | Ghanain English | 18 | 32.6 | 43.3 | 句数少 |

# 吵的时候：默认大号（cohere2-en-cap）对“更快”（cohere2nano-en-cap），云端运行 51690620133，同一批 1570 句嘈杂

```
cohere2-en-cap noisy   Chinese 64 错45.5 漏15.0
cohere2-en-cap noisy   Indonesian 24 错35.5 漏10.0
cohere2-en-cap noisy   Indonesian English 38 错67.2 漏22.6
cohere2-en-cap noisy   Japanese 35 错46.8 漏18.9
cohere2-en-cap noisy   Mainstream US English 59 错36.2 漏14.5
cohere2-en-cap noisy   Vietnamese 58 错56.9 漏23.5
cohere2-en-cap noisy 1母语 254 错38.1 漏13.8
cohere2-en-cap noisy 2东亚东南亚 219 错50.8 漏18.5
cohere2-en-cap noisy 3印非牙买加 193 错42.1 漏18.3
cohere2-en-cap noisy 4欧洲拉美 584 错41.4 漏17.3
cohere2nano-en-cap noisy   Chinese 64 错55.6 漏15.9
cohere2nano-en-cap noisy   Indonesian 24 错38.1 漏10.0
cohere2nano-en-cap noisy   Indonesian English 38 错74.0 漏18.2
cohere2nano-en-cap noisy   Japanese 35 错57.0 漏15.2
cohere2nano-en-cap noisy   Mainstream US English 59 错42.0 漏14.5
cohere2nano-en-cap noisy   Vietnamese 58 错63.5 漏19.4
cohere2nano-en-cap noisy 1母语 254 错44.8 漏11.6
cohere2nano-en-cap noisy 2东亚东南亚 219 错58.3 漏16.3
cohere2nano-en-cap noisy 3印非牙买加 193 错47.6 漏16.2
cohere2nano-en-cap noisy 4欧洲拉美 584 错46.7 漏16.2
```

| 语言 | 模型 | 口音 | 句数 | 错误率 % | 中位 % | 备注 |
|---|---|---|---|---|---|---|
| en | cohere2-en-cap | Indonesian English | 38 | 67.8 | 63.6 | 句数少 |
| en | cohere2-en-cap | Bulgarian | 33 | 61.4 | 88.9 | 句数少 |
| en | cohere2-en-cap | Romanian | 24 | 59.7 | 47.4 | 句数少 |
| en | cohere2-en-cap | Vietnamese | 58 | 57.2 | 46.1 | 句数少 |
| en | cohere2-en-cap | Catalan | 36 | 55.7 | 78.9 | 句数少 |
| en | cohere2-en-cap | Eastern European | 40 | 53.0 | 46.2 | 句数少 |
| en | cohere2-en-cap | European | 38 | 49.4 | 43.3 | 句数少 |
| en | cohere2-en-cap | Jamaican English | 63 | 49.1 | 57.1 | 句数少 |
| en | cohere2-en-cap | Japanese | 35 | 47.1 | 48.1 | 句数少 |
| en | cohere2-en-cap | Italian | 29 | 46.1 | 33.3 | 句数少 |
| en | cohere2-en-cap | Chinese | 64 | 45.1 | 41.9 | 句数少 |
| en | cohere2-en-cap | Southern British English | 59 | 43.8 | 36.6 | 句数少 |
| en | cohere2-en-cap | Brazilian | 30 | 42.4 | 22.2 | 句数少 |
| en | cohere2-en-cap | Don't know | 39 | 42.2 | 33.3 | 句数少 |
| en | cohere2-en-cap | Spanish | 60 | 41.6 | 38.1 | 句数少 |
| en | cohere2-en-cap | Nigerian English | 144 | 41.5 | 27.0 |  |
| en | cohere2-en-cap | French | 50 | 41.3 | 30.7 | 句数少 |
| en | cohere2-en-cap | Kenyan English | 24 | 40.7 | 46.2 | 句数少 |
| en | cohere2-en-cap | Scottish English | 36 | 39.8 | 34.4 | 句数少 |
| en | cohere2-en-cap | South African English | 38 | 37.0 | 38.6 | 句数少 |
| en | cohere2-en-cap | Mainstream US English | 59 | 36.1 | 33.3 | 句数少 |
| en | cohere2-en-cap | Indonesian | 24 | 35.6 | 26.2 | 句数少 |
| en | cohere2-en-cap | Latin American | 61 | 35.3 | 30.0 | 句数少 |
| en | cohere2-en-cap | Dutch | 38 | 34.0 | 30.5 | 句数少 |
| en | cohere2-en-cap | Irish English | 62 | 34.0 | 38.8 | 句数少 |
| en | cohere2-en-cap | Ghanain English | 18 | 32.9 | 38.1 | 句数少 |
| en | cohere2-en-cap | Latin | 32 | 32.0 | 26.8 | 句数少 |
| en | cohere2-en-cap | Indian English | 264 | 30.4 | 16.7 |  |
| en | cohere2-en-cap | German | 37 | 30.2 | 33.3 | 句数少 |
| en | cohere2-en-cap | Egyptian | 37 | 26.7 | 31.8 | 句数少 |

| 语言 | 模型 | 口音 | 句数 | 错误率 % | 中位 % | 备注 |
|---|---|---|---|---|---|---|
| en | cohere2nano-en-cap | Indonesian English | 38 | 74.5 | 73.2 | 句数少 |
| en | cohere2nano-en-cap | Romanian | 24 | 68.8 | 49.9 | 句数少 |
| en | cohere2nano-en-cap | Vietnamese | 58 | 63.8 | 59.5 | 句数少 |
| en | cohere2nano-en-cap | Bulgarian | 33 | 63.1 | 80.0 | 句数少 |
| en | cohere2nano-en-cap | Catalan | 36 | 60.0 | 71.4 | 句数少 |
| en | cohere2nano-en-cap | European | 38 | 58.9 | 50.0 | 句数少 |
| en | cohere2nano-en-cap | Japanese | 35 | 57.1 | 50.0 | 句数少 |
| en | cohere2nano-en-cap | Chinese | 64 | 55.2 | 56.2 | 句数少 |
| en | cohere2nano-en-cap | Eastern European | 40 | 52.6 | 50.0 | 句数少 |
| en | cohere2nano-en-cap | Southern British English | 59 | 52.3 | 50.0 | 句数少 |
| en | cohere2nano-en-cap | Jamaican English | 63 | 50.9 | 56.2 | 句数少 |
| en | cohere2nano-en-cap | Kenyan English | 24 | 50.4 | 53.1 | 句数少 |
| en | cohere2nano-en-cap | Italian | 29 | 49.8 | 34.0 | 句数少 |
| en | cohere2nano-en-cap | Brazilian | 30 | 49.4 | 28.5 | 句数少 |
| en | cohere2nano-en-cap | French | 50 | 49.1 | 33.3 | 句数少 |
| en | cohere2nano-en-cap | Scottish English | 36 | 49.0 | 46.2 | 句数少 |
| en | cohere2nano-en-cap | Nigerian English | 144 | 47.9 | 36.9 |  |
| en | cohere2nano-en-cap | Don't know | 39 | 47.8 | 41.7 | 句数少 |
| en | cohere2nano-en-cap | Spanish | 60 | 46.5 | 52.0 | 句数少 |
| en | cohere2nano-en-cap | Dutch | 38 | 42.8 | 38.6 | 句数少 |
| en | cohere2nano-en-cap | South African English | 38 | 42.8 | 43.7 | 句数少 |
| en | cohere2nano-en-cap | Mainstream US English | 59 | 41.8 | 42.9 | 句数少 |
| en | cohere2nano-en-cap | Latin American | 61 | 41.3 | 37.5 | 句数少 |
| en | cohere2nano-en-cap | Irish English | 62 | 39.2 | 34.3 | 句数少 |
| en | cohere2nano-en-cap | Indonesian | 24 | 38.3 | 25.0 | 句数少 |
| en | cohere2nano-en-cap | Latin | 32 | 35.8 | 28.4 | 句数少 |
| en | cohere2nano-en-cap | Indian English | 264 | 35.7 | 25.0 |  |
| en | cohere2nano-en-cap | Ghanain English | 18 | 33.2 | 38.1 | 句数少 |
| en | cohere2nano-en-cap | Egyptian | 37 | 30.9 | 33.3 | 句数少 |
| en | cohere2nano-en-cap | German | 37 | 30.9 | 34.3 | 句数少 |

