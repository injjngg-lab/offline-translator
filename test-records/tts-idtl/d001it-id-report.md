# 印尼语朗读候选（72 句：对话台词 30、FLEURS 书面句 30、带数字/钟点/英文词 12；2 线程 CPU）

回听错误率 = 合成语音交给识别模型听回来、和原文比的词错误率（越低越清楚；识别模型自己也会错，只用来比候选）。

| 候选 | 回听错误率 | 对话台词 | 带数字句 | 没出声的句数 | 每句耗时 s | 实时率 |
|---|---|---|---|---|---|---|
| Supertonic 3（印尼语，App 现有） + 数字先写成读法 | 7.4% | 18.8% | 5.1% | 0 | 1.31 | 0.193 |
| Supertonic 3（印尼语，App 现有） | 14.4% | 30.6% | 34.6% | 0 | 1.44 | 0.214 |
| MMS 印尼语 + 数字先写成读法 | 18.6% | 40.4% | 14.7% | 0 | 1.98 | 0.293 |
| MMS 印尼语 | 24.7% | 40.4% | 59.6% | 0 | 1.91 | 0.294 |

## 带数字的句子听回来的样子

**Supertonic 3（印尼语，App 现有）**

- Penerbangan GA812 ke Shanghai berangkat pukul 7:40 dari terminal 3. → Penerbangan Gia Zapam 2 V ke Shanghai berangkat pukul 7.40 dari Terminal 3.
- Totalnya Rp 235.000, bisa bayar pakai kartu. → Totalnya RP 2 pasut cuma 0.05 ribu bisa bayar pakai kartu.
- Kita ketemu tanggal 15 Maret jam 18.30 di pintu keluar nomor 3. → Kita ketemu tanggal 19 Maret jam malam dasin TV di pintu keluar nomor D.
- Suhu badannya 38,5 derajat. → Suhu badannya tiapapun akumaman derajat.
- Harga tiketnya 1.250.000 rupiah untuk 2 orang. → Harga tiketnya Satu Diodia 20.000 rupiah untuk 2 orang.
- Diskonnya 20% sampai hari Minggu. → Diskonnya 20% sampai hari Minggu.
- Kamar saya nomor 1208 di lantai 12. → Kamar saya nomor 2 pelat di lantai 2.
- Nomor HP saya 081234567890. → Nomor HP saya yu di di shinsentu fadrosem at 70-20.
- Naik bus nomor 46, turun setelah 5 halte. → Naik bus nomor Fapru 6, turun setelah Lim Halti.
- Tahun 2026 saya berumur 35 tahun. → Tahun 2026 saya berumur 3,5 tahun.
- Download aplikasinya dulu, terus login pakai email. → Download aplikasinya dulu, terus login pakai email.
- Meeting-nya dipindah ke jam 10:15 besok pagi. → Meetingnya dipindah ke jam Sabtu 11 besok pagi.

**Supertonic 3（印尼语，App 现有） + 数字先写成读法**

- Penerbangan GA812 ke Shanghai berangkat pukul 7:40 dari terminal 3. → Penerbangan GA-812 ke Shanghai berangkat pukul 7.40 dari Terminal 3.
- Totalnya Rp 235.000, bisa bayar pakai kartu. → Totalnya Rp. 235.000 bisa bayar pakai kartu.
- Kita ketemu tanggal 15 Maret jam 18.30 di pintu keluar nomor 3. → Kita ketemu tanggal 15 Maret, jam 18.30 di pintu keluar nomor 3.
- Suhu badannya 38,5 derajat. → Suhu badannya 38,5 derajat.
- Harga tiketnya 1.250.000 rupiah untuk 2 orang. → Harga tiketnya Rp 1.250.000 untuk dua orang.
- Diskonnya 20% sampai hari Minggu. → Diskonnya 20% sampai hari Minggu.
- Kamar saya nomor 1208 di lantai 12. → Kamar saya nomor 1208 di lantai 12.
- Nomor HP saya 081234567890. → Nomor HAP saya 081234567890.
- Naik bus nomor 46, turun setelah 5 halte. → Naik bus nomor 46, turun setelah 5 halte.
- Tahun 2026 saya berumur 35 tahun. → Tahun 2026 saya berumur 35 tahun.
- Download aplikasinya dulu, terus login pakai email. → Download aplikasinya dulu, terus login pakai email.
- Meeting-nya dipindah ke jam 10:15 besok pagi. → Meetingnya dipindah ke jam 10.15 besok pagi.

**MMS 印尼语**

- Penerbangan GA812 ke Shanghai berangkat pukul 7:40 dari terminal 3. → Penerbangan gaduh ke Shanghai berangkat pukul dari terminal.
- Totalnya Rp 235.000, bisa bayar pakai kartu. → Totalnya harbin, lebih bisa bayar pakai kartu.
- Kita ketemu tanggal 15 Maret jam 18.30 di pintu keluar nomor 3. → Kita ketemu tanggal V Maret, James. Di pintu keluar nomor.
- Suhu badannya 38,5 derajat. → Su badannya hiderajak
- Harga tiketnya 1.250.000 rupiah untuk 2 orang. → Anda tiketnya 2.000 dan 5 rupiah untuk orang
- Diskonnya 20% sampai hari Minggu. → diskonnya sampai hari minggu
- Kamar saya nomor 1208 di lantai 12. → Kamar saya memuruk bermedut di lantai 2.
- Nomor HP saya 081234567890. → nomor saya berdua liat
- Naik bus nomor 46, turun setelah 5 halte. → Naik bus nomor 2 turun setelah dihalten.
- Tahun 2026 saya berumur 35 tahun. → Tahun dulu saya berumur di tahun.
- Download aplikasinya dulu, terus login pakai email. → download aplikasinya dulu terus mungkin pakai main
- Meeting-nya dipindah ke jam 10:15 besok pagi. → Martinnya dipindah ke jam sip Gil besok padi

**MMS 印尼语 + 数字先写成读法**

- Penerbangan GA812 ke Shanghai berangkat pukul 7:40 dari terminal 3. → Penerbangan G-81-2 ke Sanghai berangkat pukul 7.40 dari Terminal 3.
- Totalnya Rp 235.000, bisa bayar pakai kartu. → Totalnya Rp 235.000 bisa bayar pakai kartu.
- Kita ketemu tanggal 15 Maret jam 18.30 di pintu keluar nomor 3. → Kita ketemu tanggal 15 Maret jam 18.30 di pintu keluar nomor 3.
- Suhu badannya 38,5 derajat. → Su, badannya 38,5 derajat. Su, badannya 38,5 derajat.
- Harga tiketnya 1.250.000 rupiah untuk 2 orang. → Harga tiketnya 1.250.000 rupiah untuk 2 orang.
- Diskonnya 20% sampai hari Minggu. → diskonnya 20% sampai hari minggu
- Kamar saya nomor 1208 di lantai 12. → Kamar, saya nomor 1208 di lantai 12.
- Nomor HP saya 081234567890. → Mongor saya 081234567890
- Naik bus nomor 46, turun setelah 5 halte. → Naik bus nomor 46 turun setelah 5 halten.
- Tahun 2026 saya berumur 35 tahun. → Tahun 2026 saya berumur 35 tahun.
- Download aplikasinya dulu, terus login pakai email. → download aplikasinya dulu terus begini pakai kemayen
- Meeting-nya dipindah ke jam 10:15 besok pagi. → Mehetingnya dipindah ke jam 10.15 besok padi.

