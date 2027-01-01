# 參考文獻整理

這份文件列出 FabPulse 參考過的每一份文獻：談的是哪一段製程、幾奈米、工廠規模、我們做了哪一部分，以及哪些沒有採用。各種狀況的說明與展示方式見 [fab-scenarios.md](fab-scenarios.md)。

閱讀日期是 2026 年 12 月 30 日，[24] 是 12 月 31 日，[25]、[26] 是 2027 年 1 月 1 日。

## 先看結論

- **FabPulse 沒有對應任何奈米節點。** 16 步流程是教學用的簡化 CMOS 前段，設備、部門、配方與數值都是虛構的。
- **讀過的論文與專利，在讀到的範圍內都沒有寫明幾奈米。** 表中寫「未註明」，不自行推測。
- 有提到奈米數的只有台積電的兩則新聞（文獻 6、22），而且都只看過摘要，只當作背景，不是演算法的依據。

閱讀程度分成三種：

| 標示 | 意思 |
|---|---|
| 已讀 | 讀過與本專案有關的主要章節 |
| 部分 | 只讀了開頭或相關段落 |
| 摘要 | 網站不開放程式讀取或需要付費，只看過搜尋摘要；引用前請自行確認原文 |

## 依功能查文獻

| FabPulse 的功能 | 文獻 | 製程或站點 | 奈米節點 | 程式位置 |
|---|---|---|---|---|
| 等待時間超過期限就扣留 | [1]、[2]、[9] | 濕式清洗到爐管、乾蝕刻 | 未註明 | `lot/service/LotTracker`、`event/service/LotWatcher`、`process_step.max_queue_minutes` |
| 檢查步驟、設備與配方 | [1]、[3] | 全部站點 | 未註明 | `lot/service/LotTracker` |
| 系統紀錄與現場不一致 | [4] | 全部站點 | 未註明 | `lot/service/LotTracker`、`event/service/LotWatcher` |
| 溫度、壓力的 3 個標準差管制界限 | [5] | 通用統計方法 | 不適用 | `application.yml` 的 `fabpulse.alarm.control-limits` |
| 依設備與日期找出受影響的批次 | [6] | 黃光（光阻） | 12／16 奈米（媒體報導） | `lot_step`、`GET /api/v1/lots` |
| 依光阻批號找出並扣留受影響的批次 | [6] | 黃光（光阻） | 12／16 奈米（媒體報導） | `material/service/MaterialService`、`material_lot`、`lot_step.material_code` |
| 曝光重工，重新走流程 | [2] | 黃光 | 未註明 | `lot/service/ReworkRoute`、`lot_rework` |
| 設備時間依 E10 分類 | [11]、[12]、[13]、[2] | 全部設備 | 不適用 | `statistics/service/StatusTimeline` |
| WIP 數量、趨勢與 Little's Law | [15] | 全廠 | 未註明 | `statistics/service/WipService` |
| 每一站的標準時間、超時警告 | [24]；提醒與警告的門檻是自行設計 | 全部站點 | 未註明 | `process_step.standard_minutes`、`event/service/OvertimeWarnings` |
| 站點的輪班人員與現在值班的人 | [25]；每站人數與換班時間是自行設計 | 全部站點 | 不適用 | `employee/service/ShiftSchedule`、`station_owner` |
| 有狀況時先找值班人員，再找負責人 | [26]；順序是自行設計 | 全部站點 | 未註明 | `employee/service/StationService` |
| 瓶頸站超過上限時建議暫停投片 | [14]、[15] | 擴散、黃光、離子植入（模型的三個站） | 未註明 | `WipService`、`fabpulse.wip.bottleneck-limit` |
| 瓶頸站全部停擺時建議暫停投片 | [16] | 瓶頸站 | 未註明 | `WipService` |
| 部門借用設備與借用用途 | [17]、[21] | 金屬化、黃光、蝕刻、測試 | 未註明；[21] 是次微米 | `loan/domain/LoanPurpose`、`loan/service/LoanService` |
| 預約時段，不能重複借出 | [20] | 全部設備 | 未註明 | `loan/service/LoanService` |
| 驗證通過才能歸還，沒通過要重新驗證 | [18]、[19] | 保養後的製程設備 | 未註明 | `loan/domain/LoanAction` |
| 各部門的借用時間與占比 | [17] | 全廠 | 未註明 | `statistics/service/LoanUsageService` |

## 每一份文獻

### 批次與製程異常

#### [1] 等待時限（CQT）加入 SMT2020 模擬模型

- **出處**：D. Kopp, M. Hassoun, A. Kalir, L. Mönch, [Integrating Critical Queue Time Constraints into SMT2020 Simulation Models](https://informs-sim.org/wsc20papers/194.pdf), Winter Simulation Conference 2020（已讀）
- **製程**：濕式清洗到爐管等有時限的區段
- **節點**：未註明
- **規模**：105 個機台群組、913 台設備、10 種產品、每種 242 到 583 步、最多 44 層光罩、每批 25 片
- **重點**：派工時不考慮時限，17.5% 的批次違反期限；依剩餘時間排序後降到 9.3%～9.4%
- **我們做了**：每一步可以設定期限、逾時扣留、等待中的批次依剩餘時間排序、每批 25 片
- **沒有採用**：自動派工，以及限制進入時限區段的批次數；本專案不控制設備

#### [2] SMT2020 測試模型

- **出處**：M. Hassoun, D. Kopp, L. Mönch, A. Kalir, [A New High-Volume/Low-Mix Simulation Testbed for Semiconductor Manufacturing](https://www.informs-sim.org/wsc19papers/232.pdf), Winter Simulation Conference 2019（部分）
- **製程**：全廠；提到乾蝕刻的等待時限、黃光重工、離子植入
- **節點**：未註明。文中的 300 mm 是指另一個模型（SEMATECH）的晶圓尺寸，不是奈米節點
- **重點**：約三分之一的曝光步驟會重工，比例 0.5%～2%；計畫內保養與故障要分開；工程批最多占在製品的三分之一
- **我們做了**：蝕刻步驟的等待時限、保養與故障分開統計
- **沒有採用**：依比例隨機產生重工、急件優先

#### [3] MES 廠商的半導體功能說明

- **出處**：Critical Manufacturing, [Advanced MES Capabilities for Semiconductor](https://www.criticalmanufacturing.com/wp-content/uploads/2024/09/Advanced-MES-Capabilities-for-Semiconductor.pdf)（摘要；廠商文件，不是學術論文）
- **製程**：全部站點
- **節點**：未註明
- **我們做了**：開始加工時檢查配方是否正確

#### [4] 實物與資料不一致的專利

- **出處**：[US 7286891, System and method for correcting material and data mismatch in an automated manufacturing environment](https://image-ppubs.uspto.gov/dirsearch-public/print/downloadPdf/7286891)（摘要）
- **製程**：自動化產線，不限站點
- **節點**：未註明
- **我們做了**：上一步沒有完成紀錄就扣留；太久沒有進度時提醒人員確認。做法是自行設計的，不是照專利的方法

#### [5] 管制圖

- **出處**：NIST/SEMATECH e-Handbook of Statistical Methods, [6.3.2 What are Variables Control Charts?](https://itl.nist.gov/div898/handbook/pmc/section3/pmc32.htm)（已讀）
- **製程**：通用統計方法
- **節點**：不適用
- **重點**：只用 3 個標準差，平均 371 點誤報一次；加上 Western Electric 規則後約 92 點一次
- **我們做了**：3 個標準差的警報
- **沒有採用**：Western Electric 規則，因為誤報會太多

#### [6] 台積電晶圓十四 B 廠光阻事件

- **出處**：台積電, [TSMC Details Impact of Fab 14B Photoresist Material Incident](https://pr.tsmc.com/english/news/1984), 2019（摘要）；節點與偵測日期來自 [AnandTech 的報導](https://www.anandtech.com/show/13975)（摘要）
- **製程**：黃光，光阻材料
- **節點**：12／16 奈米，來自媒體報導
- **重點**：一批光阻含有異常處理的成分，2019 年 1 月 19 日因良率低於預期而發現；公司估計第一季營收減少約 5.5 億美元。媒體報導的受影響晶圓數不一致，台積電沒有證實，所以這裡不引用
- **我們做了**：查詢某段時間經過某台設備的批次
- **沒有採用**：光阻以外的原料；目前只記錄光阻批號

#### [7] 腔體之間的差異

- **出處**：A. Chouichi, J. Blue, C. Yugma, F. Pasqualini, [The Detection and the Control of Machine/Chamber Mismatching in Semiconductor Manufacturing](https://www.informs-sim.org/wsc18papers/includes/files/319.pdf), Winter Simulation Conference 2018（部分）
- **製程**：多腔體設備的監控；意法半導體 Crolles 廠，多樣少量生產，超過 200 道製程
- **節點**：未註明
- **沒有實作**：需要晶圓量測資料，目前只有溫度與壓力

#### [8] 台積電電腦病毒事件

- **出處**：台積電, [TSMC Details Impact of Computer Virus Incident](https://pr.tsmc.com/english/news/1969), 2018（摘要）
- **製程**：台灣多座廠的機台與搬運系統
- **節點**：摘要沒有寫哪些節點受影響
- **重點**：新機台安裝軟體時操作失誤，連上網路後擴散
- **沒有實作**：屬於網路與主機管理

#### [9] 台積電的等待時限專利

- **出處**：[US 6647307B1, Method for controlling queue time constraints in a fabrication facility](https://patents.google.com/patent/US6647307B1/en), 台積電, 2002 年申請、2003 年公告（部分）
- **製程**：有等待時限的連續站點
- **節點**：讀到的部分未註明
- **我們做了**：只用來確認「等待時限是晶圓廠實際要管理的問題」，沒有照專利的方法實作
- **沒有採用**：依下一站的能力控制批次何時進入時限區段

#### [10] 預測等待時間

- **出處**：D. Kim, B. Lee, S. Park, [Queue Time Prediction Methodology in Semiconductor Fab](https://www.informs-sim.org/wsc23papers/181.pdf), Winter Simulation Conference 2023（部分）
- **製程**：全廠，使用加入搬運系統的 SMAT2022 資料集
- **節點**：未註明
- **沒有實作**：目前是超過期限後才扣留，不會事先預測

### 設備時間分類

#### [11] SEMI E10 標準

- **出處**：[SEMI E10](https://store-us.semi.org/products/e01000-semi-e10-specification-for-definition-and-measurement-of-equipment-reliability-availability-and-maintainability-ram-and-utilization)，設備可靠度、可用度、可維護度與利用率的定義（標準需要付費，沒有讀過原文）
- **製程**：全部設備
- **節點**：不適用
- **我們做了**：依下面兩份公開資料的說明，把設備時間分類

#### [12] 說明 E10 六種狀態的專利

- **出處**：[US 5740429A](https://patents.google.com/patent/US5740429A/en), AMD, 1995 年申請、1998 年公告，依 E10 自動統計設備狀態的工具（部分，已讀六種狀態的定義）
- **製程**：全部設備
- **節點**：未註明
- **我們做了**：下表的對應；「借用」是工程時間的來源

| E10 的狀態 | FabPulse 的判斷方式 |
|---|---|
| 生產 | `RUN`，而且沒有借出 |
| 待機 | `IDLE`，而且沒有借出 |
| 工程 | 借出，用途不是保養，設備是 `RUN` 或 `IDLE` |
| 計畫停機 | 借出，用途是預防保養 |
| 非計畫停機 | `DOWN`，而且不在保養中 |
| 非排程時間 | 沒有做；假設全年無休 |

`UNKNOWN`（失聯）不屬於 E10，另外列出。

#### [13] OPC UA 對 E10 的對應範例

- **出處**：[OPC 40001-1, Example interpretation for SEMI E10](https://reference.opcfoundation.org/specs/OPC-40001-1/c-3)（部分）
- **製程**：通用機械
- **節點**：不適用
- **我們做了**：只用來對照分類；本專案沒有實作 OPC UA

### 在製品（WIP）與投片

#### [14] 依瓶頸站的 WIP 決定是否投片

- **出處**：R. Akhavan-Tabatabaei, C. F. Ruiz Salazar, [Effective WIP Dependent Lot Release Policies: A Discrete Event Simulation Approach](https://www.informs-sim.org/wsc11papers/177.pdf), Winter Simulation Conference 2011（已讀）
- **製程**：Intel Mini-Fab 模型的三個站：擴散、黃光、離子植入
- **節點**：未註明，是研究用的簡化模型
- **規模**：5 台設備、3 種設備、6 個步驟，會重複回到同一站
- **重點**：利用率最高的站是瓶頸，它的 WIP 超過 W 就停止投片。其中一組實驗（指數分布）的最佳值是 W = 7，生產週期縮短 39.33%，產出只減少 1.04%
- **我們做了**：找出瓶頸站、超過上限時建議暫停投片
- **差異**：我們的上限是 3 批，是配合模擬器同時只有 6 批的展示值。論文的 W 是用模擬試出來的，換工廠要重新找，數字不能照搬
- **沒有採用**：自動控制投片

#### [15] CONLOAD 投片規則

- **出處**：O. Rose, [CONLOAD – A New Lot Release Rule for Semiconductor Wafer Fabs](https://www.informs-sim.org/wsc99papers/123.PDF), Winter Simulation Conference 1999（部分）
- **製程**：全廠與瓶頸站的簡化模型
- **節點**：未註明
- **重點**：只看全廠總 WIP 太粗略，要看瓶頸站的負荷；Little's Law 說明 WIP、產出與週期的關係
- **我們做了**：WIP 分站統計；以「平均 WIP ÷ 產出速率」推算週期，和實際週期比較
- **沒有採用**：依每一批會增加多少加工時間計算負荷；我們只算批數

#### [16] 瓶頸站故障後的 WIP 變化

- **出處**：O. Rose, [WIP Evolution of a Semiconductor Factory After a Bottleneck Workcenter Breakdown](https://www.informs-sim.org/wsc98papers/135.PDF), Winter Simulation Conference 1998（部分）
- **製程**：瓶頸站；現象由西門子記憶體廠的主管回報
- **節點**：未註明
- **重點**：瓶頸站全部停擺後，WIP 可能幾週後仍在增加；停擺期間暫停投片可以減少 WIP，但對生產週期的幫助很小
- **我們做了**：瓶頸站沒有任何可用設備時，建議暫停投片

### 部門借用設備

#### [17] 生產與工程單位競爭產能

- **出處**：T. Ziarnetzky, L. Mönch, T. Ponsignon, H. Ehm, [Integrated Planning of Production and Engineering Activities in Semiconductor Supply Chains: A Simulation Study](https://www.informs-sim.org/wsc19papers/223.pdf), Winter Simulation Conference 2019（部分；作者來自 Hagen 大學與英飛凌）
- **製程**：前段與後段；技術開發批的例子是金屬化（鋁濺鍍、黃光、蝕刻、測試）
- **節點**：未註明
- **重點**：工程批最多可能用掉全廠 30% 的產能，這是論文引用其他研究的數字
- **我們做了**：借用用途，以及各部門借用時間占全部設備時間的比例

| 論文的工程批種類 | FabPulse 的借用用途 |
|---|---|
| PF：走完整流程，用於產品開發 | `PRODUCT_DEVELOPMENT` |
| TP：只走部分步驟，用於技術開發 | `PROCESS_DEVELOPMENT` |
| EV：確認設備功能 | `EQUIPMENT_VERIFICATION` |
| EN：測試新機台 | 沒有做；新機台還沒有登記在系統裡 |

`PREVENTIVE_MAINTENANCE`（預防保養）不是論文的種類，是為了對應 E10 的計畫停機而加上的。

#### [18] 設備驗證配方

- **出處**：[US 6732007B1, Method and apparatus for implementing dynamic qualification recipes](https://patents.google.com/patent/US6732007B1/en), AMD, 2002 年申請、2004 年公告（部分）
- **製程**：保養或閒置之後，用測試晶圓驗證製程設備
- **節點**：未註明
- **我們做了**：使用完畢後先進入「驗證中」，還不能生產
- **沒有採用**：依設備狀態自動調整驗證配方

#### [19] 用缺陷圖驗證設備

- **出處**：[US 7079966B2, Method of qualifying a process tool with wafer defect maps](https://patents.google.com/patent/US7079966B2/en), LSI Logic, 2003 年申請、2006 年公告（部分）
- **製程**：比較測試晶圓加工前後的缺陷
- **節點**：未註明
- **重點**：驗證沒有通過就修理，再重複驗證，直到通過
- **我們做了**：`FAIL` 之後留在驗證中並記錄原因，`PASS` 才歸還
- **沒有採用**：缺陷圖；結果由人員填寫

#### [20] 預約製程設備

- **出處**：[US 7289860](https://patents.google.com/patent/US7289860), AMD, 2006 年申請、2007 年公告（部分）
- **製程**：全部製程設備
- **節點**：未註明
- **重點**：替晶圓預約設備的時段，設備異常時要調整預約
- **我們做了**：借用要填時段，核准後同一台設備的時段不能重疊
- **沒有採用**：設備異常時自動改期；由人員取消後重新申請

#### [21] 研發晶圓廠的每日排程

- **出處**：D.-Y. Liao, S.-C. Chang, K.-W. Pei, C.-M. Chang, [Daily Scheduling for R&D Semiconductor Fabrication](https://scholars.lib.ntu.edu.tw/bitstreams/0293e841-df6a-41a8-8093-516e5c049569/download), IEEE Transactions on Semiconductor Manufacturing 9(4), 1996（部分）
- **製程**：工研院電子所次微米實驗室的研發產線
- **節點**：次微米，讀到的部分沒有寫確切數字
- **重點**：研發產線有工程實驗與批次暫停，設備要由不同工作共用
- **我們做了**：研發部、製程整合部可以申請借用設備
- **沒有採用**：自動產生每日排程

#### [22] 台積電不同節點共用設備

- **出處**：[TrendForce 對台積電 2026 年 4 月法說會的報導](https://www.trendforce.com/news/2026/04/16/news-tsmc-n3-tightens-on-ai-demand-arizona-2nd-fab-3nm-volume-production-in-2h27-kumamoto-in-2028/)（摘要）
- **製程**：全廠產能調配
- **節點**：**7、5、3 奈米**
- **重點**：台積電表示持續把 5 奈米設備轉為支援 3 奈米，並在 7、5、3 奈米之間彈性調配產能
- **沒有實作**：這是節點之間的產能調配，不是部門借用機台，只當作背景。FabPulse 沒有節點的欄位

#### [23] 不同製程技術共用設備

- **出處**：S. H. Muir, [Semiconductor Fabrication Capacity Gains Through Optimal Allocation of Product Loadings and Equipment Sharing Across Process Technologies](https://dspace.mit.edu/handle/1721.1/42657), MIT 碩士論文, 1997，合作公司是 Intel（只看過書目資料，沒有讀到論文）
- **製程、節點**：不清楚
- **沒有採用**：列出供之後查閱

### 加工時間

#### [24] SMT2020 資料集的加工時間

- **出處**：D. Kopp, M. Hassoun, A. Kalir, L. Mönch, SMT2020—A Semiconductor Manufacturing Testbed, IEEE Transactions on Semiconductor Manufacturing, 2020（論文只看過書目資料）。數字直接取自資料集檔案，讀的是 [PySCFabSim 收錄的副本](https://github.com/prosysscience/PySCFabSim-release/tree/HEAD/datasets/SMT2020_HVLM)（`route_3.txt`、`route_4.txt`，已讀），原始資料集在 [University of Hagen](https://p2schedgen.fernuni-hagen.de/index.php/downloads/simulation)
- **製程**：全廠，兩個大量生產的產品
- **節點**：未註明
- **性質**：這是研究用的模擬輸入，不是某一家工廠的量測值
- **我們做了**：每一站的標準時間（`process_step.standard_minutes`）、爐管一次加工好幾批
- **沒有採用**：資料集的加工時間會上下浮動，我們用固定值；爐管要湊滿 5 批才開始，我們有幾批就做幾批，展示時不用久等

每一種製程取兩個產品所有步驟的中位數，四捨五入到分鐘。資料集以每片計算的步驟換算成 25 片：有寫片與片的間隔時，是第一片的時間加上 24 個間隔；沒有寫間隔時，是每片的時間乘以 25（曝光屬於這一種）。

| FabPulse 的步驟 | 資料集的製程 | 步驟數 | 範圍（分） | 標準時間 |
|---|---|---|---|---|
| 清洗（1、10） | Wet_Etch | 240 | 11～23 | 18 分 |
| 爐管氧化（2、11） | Diffusion | 28 | 318～539 | 7 小時 29 分 |
| 氮化矽、氧化物沉積（3、6） | Dielectric | 47 | 33～59 | 46 分 |
| 曝光（4、8、13） | Litho | 124 | 36～83 | 1 小時 6 分 |
| 蝕刻（5、14） | Dry_Etch | 117 | 63～174 | 1 小時 56 分 |
| 平坦化（7、16） | Planar | 22 | 39～77 | 1 小時 4 分 |
| 離子植入（9） | Implant | 44 | 15～27 | 20 分 |
| 多晶矽、金屬沉積（12、15） | TF | 49 | 61～89 | 1 小時 11 分 |

16 步加起來約 29 小時，只算加工，不含等待與搬運。資料集沒有說明每個步驟在做什麼，所以「哪一步對應哪一種製程」是我們自己判斷的，例如把 TF 當成薄膜沉積。

### 輪班與通報

#### [25] 晶圓廠的四班二輪

- **出處**：104 玩數據，[你在狂歡我在輪班 「輪班星人」的高薪工作實錄](https://blog.104.com.tw/104data-shiftjob-semiconductor/)；[做二休二的說明](https://uptogo.com.tw/?p=296591)（都只看過搜尋摘要）
- **性質**：求職網站的文章與個人經驗，不是工廠的正式規定
- **我們做了**：日班與夜班各兩組，每班 12 小時，每組做二休二
- **沒有採用**：每月日夜班輪換；我們的組別固定日班或夜班

#### [26] 異常處置計畫（OCAP）

- **出處**：camLine，[Digital transformation on the OCAP process](https://camline.com/digital-transformation-on-the-ocap-process-semiconductor-backend)（廠商資料，只看過搜尋摘要）
- **內容**：製程超出管制界限時，照預先訂好的步驟處理，包含由誰處理與往上通報的規則
- **我們做了**：警報、設備與扣留的批次旁邊直接列出該找誰
- **沒有採用**：自動通知與逾時往上通報；沒有找到說明值班人員與設備工程師如何交接的文獻

## 自行決定、沒有文獻依據的部分

| 項目 | 目前的設定 | 說明 |
|---|---|---|
| 製程流程 | 16 步 | 常見的 CMOS 前段順序：淺溝槽隔離、井區、多晶矽閘極、金屬。沒有鰭式電晶體（FinFET）等先進製程的步驟，不能當作先進製程看待 |
| 部門與管理的設備 | 7 個部門、8 種設備 | 虛構；例如黃光部管理曝光機，不代表任何公司的組織 |
| 每一站的人員 | 1 位負責人、4 位作業員 | 虛構；真實工廠的人數依設備數量而不同 |
| 換班時間 | 7 點與 19 點 | `fabpulse.shift` |
| 等待時限 | 10 分鐘 | 配合展示速度 |
| 時間縮短的比例 | 真實的 1 小時是 10 秒 | 展示用，`fabpulse.lot.hour-length` |
| 快完成的提醒 | 剩下兩成時間，至少 3 秒 | 由網頁計算 |
| 超時多久警告 | 10 秒 | 完成的訊息可能還在路上 |
| 沒有進度就扣留 | 30 分鐘；加工中的從應該出站的時間起算 | 配合展示速度 |
| 瓶頸站上限 | 6 批 | 瓶頸通常是爐管，一次最多加工 6 批 |
| 一次借用的上限 | 14 天 | 避免設備長期被占用 |
| 借用部門不能是管理部門 | — | 自己管理的設備不需要申請 |
| 溫度、壓力的目標值 | 全部設備共用一組：溫度 65、壓力 12 | 虛構，不是真實配方；真實設備的數值依配方而不同 |
| 示範資料 | 最近 30 天 | 全部虛構 |
