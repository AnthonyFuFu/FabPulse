# 晶圓廠會遇到的狀況與本專案的做法

這份文件整理晶圓廠與 MES（製造執行系統）常見的問題，每一項都附上文獻，並說明 FabPulse 做了什麼、沒有做什麼。

- 製程流程與感測數值都是虛構的簡化版本，不代表任何公司的實際製程。
- 標示「只看過摘要」的來源沒有讀到全文，引用時請自行確認原文。

## 已經實作

### 1. 等待時間超過製程時限

兩個步驟之間不能放太久，否則晶圓表面會產生原生氧化層或受到污染。Kopp 等人把這段期限稱為 critical queue time（CQT）：前一步完成後，下一步必須在期限內開始；違反的批次很可能要報廢 [1]。典型的例子是濕式清洗到爐管 [1]；乾蝕刻區也需要這種限制 [2]。

這個問題在實際規模下很常見：同一篇論文以 105 個機台群組、913 台設備模擬，派工時不考慮時限的話，17.5% 的批次違反期限；依剩餘時間排序後降到 9.3%～9.4% [1]。

| 做法 | 位置 |
|---|---|
| 每一步可以設定最長等待時間 | `process_step.max_queue_minutes` |
| 有時限的步驟：清洗後的爐管（第 2、11 步），以及蝕刻（第 5、14 步） | `fabpulse.sql` |
| 超過期限就扣留批次，不等設備開始下一步 | `LotTracker`、`LotWatcher` |
| 等待中的批次依剩餘時間排序，最急的在前 | 批次列表 |

時限設為 10 分鐘，是配合展示速度的數字，不是真實製程的數值。本系統不派工，所以排序只供人員參考。

### 2. 用錯配方、設備或步驟

晶圓會反覆回到同一種設備：SMT2020 的資料集每個產品有 242 到 583 步，最多 44 層光罩 [1]。同一台設備在不同步驟要用不同配方，用錯就會做出錯誤的結果。業界的 MES 文件要求系統確認批次使用的是核准的配方 [3]（只看過摘要）。

設備回報開始加工時，後端會比對步驟順序、設備種類與配方，任何一項不符就扣留批次。設備已經開始加工，所以只能攔住後面的步驟，不能阻止這一步。

### 3. 系統紀錄與現場不一致

晶圓實際的位置可能與系統紀錄不同，例如設備做完了，但完成的訊息沒有送到。有專利專門處理這種實物與資料不一致的情況 [4]（只看過摘要）。

- 上一步沒有完成紀錄就開始下一步：扣留。
- 超過 30 分鐘沒有任何進度：扣留，提醒人員確認晶圓的位置。
- 後端或 Broker 剛恢復時，先等 1 分鐘處理暫存的訊息，避免誤判。

### 4. 製程數值偏移

設備不一定會停機，也可能數值慢慢偏離，繼續做出有問題的晶圓。NIST 的統計手冊以蕭華特管制圖判斷：超出中心值加減 3 個標準差，就視為製程不穩定 [5]。

運轉中的溫度或壓力超出界限時，建立 `PROCESS_OUT_OF_CONTROL` 警報。

**為什麼沒有加上 Western Electric 規則**：這些規則（例如連續 8 點在同一側）能更早發現小幅偏移，但 NIST 指出誤報會從平均每 371 點一次，增加到約每 92 點一次 [5]。本專案 16 台設備、每 15 秒一筆、每筆 2 個數值，一天約 18 萬點；即使只用 3 個標準差，若數值是常態分布，理論上一天也會有約 500 次誤報。模擬的數值是固定起伏、不會自然超出界限，所以現在沒有這個問題；接上真實資料時，要先降低取樣頻率或改用平均值。

### 5. 找出受影響的批次

2019 年台積電晶圓十四 B 廠使用了一批不合格的光阻，晶圓良率異常後才發現，公司估計第一季營收減少約 5.5 億美元 [6]（只看過摘要）。異常往往很晚才發現，所以要能回頭查「這段時間有哪些批次經過這台設備」。

- `lot_step` 保存每一步的設備、配方、開始與完成時間。
- 批次列表可以依設備與日期查詢；製程超出管制界限的警報直接連到當天經過的批次。
- 沒有做：依原料（例如光阻批號）追查。目前只記錄設備。

## 還沒有實作

| 狀況 | 文獻 | 沒有做的原因 |
|---|---|---|
| 依剩餘時限自動派工、控制進入時限區段的批次數 | [1] | 本專案的範圍不包含控制設備與派工 |
| 曝光重工：約三分之一的曝光步驟有重工，比例 0.5%～2% | [2] | 判定重工後只留下紀錄，沒有重新走流程 |
| 預防保養與故障分開統計 | [2] | 目前只有一種 `DOWN`，分不出計畫內與計畫外的停機 |
| 同型設備之間的差異（chamber matching），以及逐批調整配方（run-to-run） | [7] | 需要量測資料，目前只有溫度與壓力 |
| 爐管一次處理多個批次、急件優先 | [1]、[2] | 模擬器一台設備一次只處理一個批次 |
| 設備安裝時帶入病毒，經網路擴散到其他機台 | [8]（只看過摘要） | 屬於網路與主機管理；目前正式站只有用網路規則限制資料庫與 MQTT 的連線來源 |

建議下一步做「預防保養與故障分開統計」：不需要新的資料來源，也能讓設備統計更接近實際使用的方式。

## 如何展示

模擬器的操作見 [FabPulseSimulator](https://github.com/AnthonyFuFu/FabPulseSimulator)。

| 情境 | 結果 |
|---|---|
| `process-drift` | 約 1 到 4 分鐘後出現製程超出管制界限的警報 |
| `wrong-recipe` | 指定設備的下一個批次開始時立刻被扣留 |
| `queue-time-exceeded` | 下一個清洗完的批次在 11 分鐘後被扣留；要展示時請提早觸發 |

## 資料來源

1. D. Kopp, M. Hassoun, A. Kalir, L. Mönch, [Integrating Critical Queue Time Constraints into SMT2020 Simulation Models](https://informs-sim.org/wsc20papers/194.pdf), Winter Simulation Conference 2020.
2. M. Hassoun, D. Kopp, L. Mönch, A. Kalir, [A New High-Volume/Low-Mix Simulation Testbed for Semiconductor Manufacturing](https://www.informs-sim.org/wsc19papers/232.pdf), Winter Simulation Conference 2019.
3. Critical Manufacturing, [Advanced MES Capabilities for Semiconductor](https://www.criticalmanufacturing.com/wp-content/uploads/2024/09/Advanced-MES-Capabilities-for-Semiconductor.pdf)（廠商文件，只看過摘要）。
4. [US 7286891, System and method for correcting material and data mismatch in an automated manufacturing environment](https://image-ppubs.uspto.gov/dirsearch-public/print/downloadPdf/7286891)（只看過摘要）。
5. NIST/SEMATECH e-Handbook of Statistical Methods, [6.3.2 What are Variables Control Charts?](https://itl.nist.gov/div898/handbook/pmc/section3/pmc32.htm)
6. 台積電, [TSMC Details Impact of Fab 14B Photoresist Material Incident](https://pr.tsmc.com/english/news/1984), 2019（只看過摘要）。
7. A. Chouichi, J. Blue, C. Yugma, F. Pasqualini, [The Detection and the Control of Machine/Chamber Mismatching in Semiconductor Manufacturing](https://www.informs-sim.org/wsc18papers/includes/files/319.pdf), Winter Simulation Conference 2018.
8. 台積電, [TSMC Details Impact of Computer Virus Incident](https://pr.tsmc.com/english/news/1969), 2018（只看過摘要）。

製程流程的順序（淺溝槽隔離、井區、閘極、金屬）是常見的 CMOS 前段順序，簡化成 16 步，沒有對照特定的文獻。
