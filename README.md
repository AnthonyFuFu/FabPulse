# FabPulse 後端

模擬智慧工廠的設備監控與事件處理平台。設備資料全部由模擬器產生，沒有連接真實設備，也不代表任何公司的內部系統。完整規格見 [FABPULSE_PROJECT_SPEC.md](FABPULSE_PROJECT_SPEC.md)。

FabPulse 分成四個專案：

| 專案 | 內容 |
|---|---|
| [FabPulse](https://github.com/AnthonyFuFu/FabPulse)（這裡） | Spring Boot 後端 |
| [FabPulseSimulator](https://github.com/AnthonyFuFu/FabPulseSimulator) | 設備模擬器 |
| [fab-pulse](https://github.com/AnthonyFuFu/fab-pulse) | React 前端 |
| [ApplicationDelivery](https://github.com/AnthonyFuFu/ApplicationDelivery) | 本機 Docker Compose，以及之後的 Kubernetes 部署設定 |

## 目前進度

| 階段 | 內容 | 狀態 |
|---|---|---|
| Milestone 1 | 專案骨架：前端、後端、資料庫、健康檢查、本機環境 | 完成 |
| Milestone 2 | 設備資料與 API、模擬器、MQTT 接收、事件儲存 | 完成 |
| Milestone 3 | 設備狀態與歷史、四種警報、失聯偵測、警報確認與解除 | 完成 |
| Milestone 4 | 儀表板、設備列表、設備詳細頁、警報中心（fab-pulse），統計 API | 完成 |
| Milestone 5 | SSE 即時推送、Prometheus 指標、Grafana 儀表板、JSON 紀錄 | 完成 |
| 批次與製程異常 | 批次追蹤、等待時限、配方檢查、製程管制界限，依據見 [docs/fab-scenarios.md](docs/fab-scenarios.md) | 完成 |
| WIP 與借用設備 | 在製品統計與投片建議、部門借用設備、依 SEMI E10 分類的設備時間，文獻見 [docs/references.md](docs/references.md) | 完成 |
| 員工登入與站點負責人 | 會改變資料的操作要登入；每一站的負責人、輪班作業員與聯絡方式 | 完成 |
| Milestone 6 | CI、Kubernetes 部署設定、故障演練 | 已部署，6 項故障演練完成；SLO 待累積實際資料後訂定 |

## 使用技術

| 項目 | 版本 |
|---|---|
| 後端 | Java 21、Spring Boot 4.2.1 |
| 資料庫 | PostgreSQL 18，資料表由 [`fabpulse.sql`](fabpulse.sql) 建立 |
| MQTT | Mosquitto 2.1（Broker）、HiveMQ MQTT Client 1.4 |

## 架構

```text
模擬器 ──MQTT──► Mosquitto ──MQTT──► 後端 Spring Boot ──► PostgreSQL
                                        ▲
                                        │ /api 與 /actuator/health
瀏覽器 ──► 前端（fab-pulse 專案）────────┘
```

前端的開發伺服器與 nginx 會把 API 請求轉送到後端，瀏覽器只看到同一個網址，所以不需要設定 CORS。

### 訊息如何處理

設備把事件送到 `fabpulse/line/{lineId}/equipment/{equipmentId}/events`，後端依序處理：

1. 檢查格式、必要欄位，以及內容與 topic 是否一致。
2. 檢查設備是否登記在這條產線。
3. 用 `eventId` 去重，資料庫的唯一鍵是最後一道防線。
4. 存進 `equipment_event`，同時保留事件發生時間與實際收到時間。
5. 比目前狀態新的事件才會更新設備狀態與狀態歷史；較舊的事件只留下紀錄，標示為 `STALE`。
6. 依規則建立或自動解除警報。
7. 批次開始或完成的事件會更新批次進度，並與製程流程比對。

第 3 到 7 步在同一個交易完成，並鎖住這台設備，不會只做到一半。

無法處理的訊息存進 `rejected_message` 並註明原因，不影響後面的訊息。

後端存檔成功後才向 Broker 確認（QoS 1）。資料庫中斷或後端重啟時，訊息留在 Broker，恢復後再處理；因此可能收到重送的訊息，由去重處理。Broker 最多為後端保留 1 小時、10,000 筆。

### 警報規則

| 警報 | 嚴重程度 | 建立條件 | 解除方式 |
|---|---|---|---|
| `EQUIPMENT_DOWN` 停機 | CRITICAL | 設備進入 DOWN | 設備恢復後由人員解除 |
| `EQUIPMENT_OFFLINE` 失聯 | MAJOR | 超過 30 秒沒有回報，狀態改為 `UNKNOWN` | 恢復回報後自動解除 |
| `PROCESS_OVERTIME` 加工超時 | MAJOR | 批次超過這一站的標準時間 10 秒，還沒出站 | 批次出站後自動解除 |
| `EVENT_DELAYED` 延遲 | MINOR | 事件發生後超過 1 分鐘才送達 | 由人員解除 |
| `STATUS_FLAPPING` 頻繁切換 | MAJOR | 5 分鐘內在 RUN 與 DOWN 之間切換 6 次 | 由人員解除 |
| `PROCESS_OUT_OF_CONTROL` 製程超出管制界限 | MAJOR | 運轉中的溫度或壓力超出目標值加減 3 個標準差 | 由人員解除 |

- 處理順序是 `OPEN → ACKNOWLEDGED → RESOLVED`，要先確認才能解除；設備還沒恢復時不能解除停機警報。
- 同一台設備的同一種警報解除之前，不會重複建立，由資料庫的唯一索引保證。
- 後端、Broker 或資料庫中斷時不檢查失聯；恢復接收後再等 30 秒才開始判斷，避免誤報。
- 門檻在 `application.yml` 的 `fabpulse.alarm`。

### 批次與扣留

批次（25 片晶圓）依 `process_step` 的 16 步前進，設備以 `LOT_STARTED`、`LOT_COMPLETED` 事件回報，`data` 包含 `lotId`、`stepNo`、`recipe`，曝光步驟另外包含光阻批號 `materialLotId`。發現下列情況時扣留：

| 扣留原因 | 條件 |
|---|---|
| `QUEUE_TIME_EXCEEDED` | 上一步完成後，超過製程允許的時間還沒開始下一步 |
| `MATERIAL_BLOCKED` | 用了停用的原料，包含停用之前就用過、還在生產的批次 |
| `MISPROCESS` | 步驟順序、設備種類或配方與流程不符，或上一步沒有完成的紀錄 |
| `STALLED` | 超過 30 分鐘沒有任何進度；加工中的批次從應該出站的時間起算 |

- 狀態是 `WAITING`、`PROCESSING` 交替到 `COMPLETED`；被扣留時是 `HOLD`，由人員判定。報廢或可以使用後變成 `CLOSED`；重工則回到曝光步驟，變回 `WAITING`。
- 只有剛曝光完、還沒進行下一步，而且之前的步驟沒有用過停用原料的批次可以重工，其他情況回 409。
- 判定只留下紀錄，不會派工或控制設備。
- 每一站的標準時間在 `process_step.standard_minutes`，進站時算出應該出站的時間，存在 `lot_step.due_at`。標準時間的 1 小時預設縮成 10 秒，由 `LOT_HOUR_LENGTH` 設定，必須與模擬器相同；設成 `1h` 就是真實時間。
- 門檻在 `application.yml` 的 `fabpulse.lot` 與 `fabpulse.alarm.control-limits`；每一步的時限在 `process_step`。
- 每一項的文獻依據，以及還沒有做的部分，見 [docs/fab-scenarios.md](docs/fab-scenarios.md)。

### 在製品與借用設備

- **WIP**：已經投片、還沒完成的批次，包含扣留中的。瓶頸站（加工時間比例最高的設備種類）的批次超過 `fabpulse.wip.bottleneck-limit`，或沒有可用設備時，建議暫停投片。系統只給建議，不控制投片。
- **借用流程**：`REQUESTED → APPROVED → IN_USE → QUALIFYING → RETURNED`；申請可以退回（`REJECTED`）或取消（`CANCELLED`）。使用完畢要驗證通過才能歸還。
- 同一台設備核准的時段不能重疊，一次最多 14 天；自己部門管理的設備不需要申請。
- 設備停機、失聯或正在加工批次時不能開始使用；預防保養可以在停機時開始。
- 借出的設備不能加工生產批次，發現時以 `MISPROCESS` 扣留。
- 部門與各部門管理的設備種類在 `department` 與 `equipment_group`，都是虛構的。

### 員工登入

- 查看不需要登入。確認與解除警報、投片、判定批次、停用原料與借用設備必須登入，否則回 401。
- 處理人員由後端依登入的員工記錄（例如 `E101 陳柏翰`），請求裡填的名稱不會採用。
- 員工編號不分大小寫。示範員工是 `E101` 到 `E805`，另外有 `admin`，密碼都是 `123456`，只供展示，正式使用前必須更換。資料庫只存 BCrypt 雜湊。
- 登入狀態存在伺服器的 session，12 小時（一個班）沒有操作就失效；後端重新啟動後要再登入一次。Cookie 是 `HttpOnly`、`SameSite=Strict`，經過 HTTPS 時加上 `Secure`。
- 目前每位員工能做的操作都相同，沒有依職務區分權限。

### 站點負責人

每一種設備是一個站點，由一位負責人（設備工程師）與四組輪班的作業員負責，資料在 `employee` 與 `station_owner`。要換人時直接修改這兩張表，再執行一次 `fabpulse.sql` 不會覆蓋。

現在值班的人依四班二輪計算：日班 7 點到 19 點是 A、B 組，夜班是 C、D 組，每組做二休二。時間與起算日在 `application.yml` 的 `fabpulse.shift`。

姓名、分機與郵件全部是虛構的。

### 即時推送

瀏覽器連到 `/api/v1/stream` 後，設備狀態、警報、批次或借用改變時會收到通知：

| 事件 | 內容 |
|---|---|
| `connected` | 連線成功；重新連線時也會收到，前端藉此補查中斷期間的資料 |
| `equipment-status` | `equipmentId`、`previousStatus`、`newStatus`、`changedAt` |
| `alarm` | `alarmId`、`equipmentId`、`alarmType`、`severity`、`status` |
| `lot` | `lotId`、`status`、`holdReason` |
| `loan` | `loanId`、`equipmentId`、`status` |

- 資料庫交易成功後才推送，被還原的改變不會送出。
- 倒數不靠推送：後端只在進站與出站時通知，並給應該出站的時間，每秒的變化由瀏覽器計算。超時由後端每 5 秒檢查，沒有人開網頁也會建立警報。
- 每個連線各自排隊傳送，網路慢的瀏覽器不會拖慢事件處理；累積太多時會中斷，由瀏覽器重新連線。
- 沒有改變時每 15 秒送一次訊號維持連線。最多 200 個連線，超過時回傳 503。

## 監控

分成兩個地方：工廠的狀況（設備、產出、扣留與警報）看網站的「監控」頁；程式的狀況（回應時間、記憶體、資料庫連線、MQTT）看 Grafana。

本機的 Prometheus 與 Grafana 由 [ApplicationDelivery](https://github.com/AnthonyFuFu/ApplicationDelivery/tree/master/applications/fabpulse) 啟動，儀表板也放在那裡。

| 指標 | 說明 |
|---|---|
| `fabpulse_mqtt_connected` | 是否已連上 MQTT Broker |
| `fabpulse_mqtt_messages_received_total` | 從 MQTT 收到的訊息 |
| `fabpulse_mqtt_messages_rejected_total` | 拒收的訊息，依 `reason` 分類 |
| `fabpulse_equipment_events_processed_total` | 處理完成的訊息，`result` 為 `STORED`、`DUPLICATE`、`REJECTED` |
| `fabpulse_event_processing_duration_seconds` | 處理一筆訊息的時間 |
| `fabpulse_event_delivery_lag_seconds` | 事件發生到後端收到的時間 |
| `fabpulse_event_database_errors_total` | 處理訊息時，因為資料庫無法使用而重試的次數 |
| `fabpulse_equipment_current_state` | 各狀態的設備數，每 10 秒更新；資料庫無法使用時為 `NaN` |
| `fabpulse_equipment_status_changes_total` | 設備改變成各狀態的次數 |
| `fabpulse_open_alarms` | 還沒解除的警報數，依 `type` 與 `status` 分類 |
| `fabpulse_alarms_raised_total` | 建立的警報，依 `type` 分類 |
| `fabpulse_lots_in_process` | 還在產線上的批次數，依 `status` 分類 |
| `fabpulse_lots_held_total` | 被扣留的批次，依 `reason` 分類 |
| `fabpulse_stream_connections` | 目前的即時推送連線數 |

另外有 Spring Boot 內建的 HTTP、JVM 與資料庫連線池指標。標籤不放設備代碼，避免指標數量隨設備增加；個別設備的歷史由資料庫查詢。

服務指標（SLI）與計算方式如下。目標值（SLO）等正式環境累積足夠的資料後，依實測結果訂定。

| SLI | 計算方式 |
|---|---|
| API 成功率 | `http_server_requests_seconds_count` 中不是 5xx 的比例 |
| API 回應時間 | `http_server_requests_seconds` 的第 95 百分位 |
| 事件處理成功比例 | `fabpulse_equipment_events_processed_total` 中不是 `REJECTED` 的比例 |
| 事件處理延遲 | `fabpulse_event_delivery_lag_seconds` 與 `fabpulse_event_processing_duration_seconds` 的第 95 百分位 |

`prod` 環境的紀錄輸出成 JSON（Elastic Common Schema），包含 `equipmentId`、`alarmId`、`reason` 等欄位，方便日後集中查詢；其他環境維持一般文字。還沒有整合 OpenSearch，因為目前的環境沒有架設。

## 故障演練

實測 Broker 中斷、後端重啟、資料庫中斷、大量錯誤訊息、部署錯誤版本與設備停止回報，現象、處理方式與恢復時間見 [docs/incident-drills.md](docs/incident-drills.md)。

## 部署

網址：https://fabpulse.anthonyfu.duckdns.org 。展示用的網站，任何人都能查看，登入後才能修改資料；另外限制每個 IP 修改資料的頻率。

GitHub Actions 執行測試、檢查相依套件、建置 Image，並在 `master` 建立版本 tag `1.0.N`。Kubernetes 設定集中在 [ApplicationDelivery](https://github.com/AnthonyFuFu/ApplicationDelivery/tree/master/applications/fabpulse)，由 Argo CD 同步。

## 啟動

需要 Java 21、PostgreSQL 16 以上與 MQTT Broker（Mosquitto 2.1）。

### 1. 建立資料庫

先建立資料庫，再執行 [`fabpulse.sql`](fabpulse.sql)，依序建立資料表、16 台虛構設備，以及最近 30 天的假資料（感測數值是最近 7 天）：

```bash
createdb -U postgres fabpulse
psql -U postgres -d fabpulse -v ON_ERROR_STOP=1 -f fabpulse.sql
```

也可以用 pgAdmin 或 DBeaver 連到 `fabpulse` 資料庫後，執行整份檔案。

整個專案只有這一份 SQL，可以重複執行，已經有的資料會保留。後端啟動時只檢查欄位是否符合，沒有先執行就會啟動失敗。

假資料的時間以執行當下往回推算。想要重新產生，先停止後端，執行 `dropdb -U postgres fabpulse`，再照上面的步驟做一次。

修改資料表時，直接改 `fabpulse.sql`，已經在使用的資料庫要另外執行對應的 `ALTER TABLE`。加入批次功能之前建立的資料庫，因為事件與警報的種類有增加，請重新建立。加入借用、原料與重工功能時，再執行一次整份檔案即可（包含投片功能），會補上新的資料表與欄位（包含員工與站點負責人）；已經有事件的資料庫不會加入借用的假資料。

### 2. 選擇環境

在 `application.yml` 的 `spring.profiles.active` 改成這台電腦的名稱，或設定環境變數 `SPRING_PROFILES_ACTIVE`：

| 環境 | 資料庫 |
|---|---|
| `local`（預設）、`r5-2600-windows`、`r5-2600-wsl`、`i5-10400f-windows`、`hx370-windows`、`mac` | 自己安裝的 PostgreSQL，`localhost:5432` |
| `docker` | 由 Docker Compose 啟動，`localhost:5433`，第一次啟動時自動執行 `fabpulse.sql` |
| `prod` | 全部由環境變數提供，缺少時無法啟動 |

各台開發機的資料庫密碼寫在各自的區塊，和自己安裝時設定的不同就改那一行。

### 3. 啟動 MQTT Broker

使用自己安裝的 [Mosquitto](https://mosquitto.org/download/)，預設連線到 `localhost:1883`。沒有啟動時後端仍能執行，只是收不到設備訊息，並會持續嘗試重新連線。

有 Docker 時，可以用下面的指令同時啟動 Broker 與 `docker` 環境的資料庫。`ApplicationDelivery` 要放在和這個專案同一層的資料夾：

```bash
docker compose -f ../ApplicationDelivery/applications/fabpulse/local/docker-compose.yml up -d
```

### 4. 啟動後端

- **STS**：`File → Import → Existing Maven Projects`，選這個資料夾，再對 `FabPulseApplication` 按右鍵選 `Run As → Spring Boot App`。
- **指令**：`./mvnw spring-boot:run`，Windows 改用 `mvnw.cmd`。

打開 http://localhost:8080/api/v1/equipment 可以看到設備清單。需要即時的設備訊息時，依 [FabPulseSimulator](https://github.com/AnthonyFuFu/FabPulseSimulator) 的說明啟動模擬器；網頁畫面請看 [fab-pulse](https://github.com/AnthonyFuFu/fab-pulse)。

## 查詢被拒收的訊息

模擬器可以觸發停機、重複、延遲、無效訊息等情境，做法見 [FabPulseSimulator](https://github.com/AnthonyFuFu/FabPulseSimulator)。無法處理的訊息用下面的指令查詢：

```bash
psql -U postgres -d fabpulse -c "SELECT received_at, reason, detail FROM rejected_message ORDER BY id DESC LIMIT 10"
```

## 環境變數

| 環境變數 | 預設值 |
|---|---|
| `SPRING_PROFILES_ACTIVE` | `local` |
| `DB_URL`、`DB_USERNAME`、`DB_PASSWORD` | 只有 `prod` 使用，沒有預設值 |
| `MQTT_HOST`、`MQTT_PORT` | `localhost`、`1883` |
| `MQTT_USERNAME`、`MQTT_PASSWORD` | 空白，不登入 |
| `LOT_HOUR_LENGTH` | `10s`，標準時間的 1 小時代表多久 |
| `MQTT_CLIENT_ID` | `fabpulse-backend` |

設定檔裡的密碼只供本機開發，正式環境的密碼不能提交到 Git。

## API

| 方法 | 路徑 | 說明 |
|---|---|---|
| GET | `/api/v1/equipment` | 設備清單 |
| GET | `/api/v1/equipment/{equipmentId}` | 單一設備 |
| GET | `/api/v1/equipment/{equipmentId}/events` | 設備事件，最新發生的在前；可用 `eventType`（可用逗號填多個）、`page`、`size` |
| GET | `/api/v1/equipment/{equipmentId}/status-history` | 狀態歷史，最新的在前；`endedAt` 是 null 代表目前的狀態 |
| GET | `/api/v1/equipment/{equipmentId}/metrics` | 一段時間內的運行、閒置、停機時間與狀態時間軸 |
| GET | `/api/v1/equipment/{equipmentId}/readings` | 一段時間內的溫度與壓力，依時段平均，大約 120 點以內 |
| GET | `/api/v1/lines` | 產線代碼 |
| GET | `/api/v1/stations` | 現在值班的組別，以及每一站的設備、步驟、負責人與聯絡方式 |
| GET | `/api/v1/session` | 目前登入的員工；`employee` 是 null 代表沒有登入 |
| POST | `/api/v1/session/login` | 登入，內容為 `{"employeeId": "E101", "password": "密碼"}` |
| POST | `/api/v1/session/logout` | 登出 |
| GET | `/api/v1/dashboard` | 總覽頁的摘要：設備狀態、警報數、最近的狀態變化、最近 1 小時的訊息狀況 |
| GET | `/api/v1/alarms` | 警報清單，最新的在前 |
| GET | `/api/v1/alarms/{alarmId}` | 單一警報 |
| POST | `/api/v1/alarms/{alarmId}/acknowledge` | 確認處理，需要登入 |
| POST | `/api/v1/alarms/{alarmId}/resolve` | 解除，需要登入，內容為 `{"resolutionNote": "處理說明"}` |
| GET | `/api/v1/lots` | 批次清單，扣留中與期限最近的在前 |
| POST | `/api/v1/lots` | 投片，需要登入，內容為 `{"lotId": "我的晶片-1"}`；人員投的批次最多同時 5 個（`fabpulse.lot.max-released`） |
| GET | `/api/v1/lots/{lotId}` | 單一批次；加工中時包含設備、應該出站的時間 `stepDueAt` 與真實的標準時間 `stepStandardMinutes` |
| GET | `/api/v1/lots/{lotId}/steps` | 完整流程，以及每一步的標準時間、實際的設備、配方與等待時間 |
| POST | `/api/v1/lots/{lotId}/dispose` | 判定扣留的批次，需要登入，內容為 `{"disposition": "REWORK", "note": "判定說明"}` |
| GET | `/api/v1/monitoring` | 最近幾小時（`hours`，1 到 24）全部設備的狀態時間軸，以及各時段的產出、扣留與警報 |
| GET | `/api/v1/wip` | 在製品數量、各站負荷、生產週期、趨勢與投片建議 |
| GET | `/api/v1/departments` | 部門清單 |
| GET | `/api/v1/lots/{lotId}/reworks` | 重工紀錄 |
| GET | `/api/v1/materials` | 原料批號清單，可用 `blocked`（`true` 或 `false`）與 `keyword` 篩選 |
| GET | `/api/v1/materials/{materialLotId}` | 單一原料批號，以及用過它的批次數 |
| POST | `/api/v1/materials/{materialLotId}/block` | 停用原料並扣留受影響的批次，需要登入，內容為 `{"reason": "停用原因"}` |
| GET | `/api/v1/loans` | 借用清單 |
| GET | `/api/v1/loans/{loanId}` | 單一借用 |
| GET | `/api/v1/loans/{loanId}/logs` | 借用的操作紀錄 |
| POST | `/api/v1/loans` | 申請借用，需要登入，範例見下方 |
| POST | `/api/v1/loans/{loanId}/actions` | 處理借用，需要登入，內容為 `{"action": "APPROVE", "note": "說明"}` |
| GET | `/api/v1/loan-usage` | 各部門借用設備的時間 |
| GET | `/api/v1/equipment/{equipmentId}/loan-impact` | 借出這台設備對生產的影響 |
| GET | `/api/v1/stream` | 即時推送設備狀態、警報、批次與借用的改變（SSE） |
| GET | `/actuator/prometheus` | 監控指標，只供內部的 Prometheus 讀取 |
| GET | `/actuator/health` | 後端、資料庫與 MQTT 的狀態 |
| GET | `/actuator/health/liveness` | 程式是否存活 |
| GET | `/actuator/health/readiness` | 是否可以接受請求 |

設備清單可用的參數：

| 參數 | 說明 |
|---|---|
| `status` | `RUN`、`IDLE`、`DOWN`、`UNKNOWN` |
| `lineId` | 產線代碼，完全相符 |
| `keyword` | 比對設備代碼與名稱，不分大小寫 |
| `page`、`size` | 從 0 開始；每頁預設 20 筆，最多 100 筆 |
| `sort` | `欄位,asc` 或 `欄位,desc`，例如 `name,desc` |

警報清單可用的參數：

| 參數 | 說明 |
|---|---|
| `equipmentId` | 設備代碼，完全相符 |
| `status` | `OPEN`、`ACKNOWLEDGED`、`RESOLVED`，可用逗號填多個 |
| `severity` | `CRITICAL`、`MAJOR`、`MINOR` |
| `alarmType` | 上面警報規則表的五種 |
| `from`、`to` | 建立時間的範圍，例如 `2026-05-15T00:00:00Z`；包含 `from`，不包含 `to` |
| `page`、`size` | 與設備清單相同 |

批次清單可用的參數：

| 參數 | 說明 |
|---|---|
| `status` | `WAITING`、`PROCESSING`、`HOLD`、`COMPLETED`、`CLOSED`，可用逗號填多個 |
| `equipmentId` | 曾經在這台設備加工的批次 |
| `materialLotId` | 用過這批原料的批次 |
| `released` | `true` 只列出人員投的批次，`false` 只列出自動投入的 |
| `keyword` | 比對批次編號，不分大小寫 |
| `from`、`to` | 有填 `equipmentId` 時是在這台設備加工的時間，沒有填時是投片時間 |
| `page`、`size` | 與設備清單相同 |

借用清單可用的參數：

| 參數 | 說明 |
|---|---|
| `status` | `REQUESTED`、`APPROVED`、`REJECTED`、`CANCELLED`、`IN_USE`、`QUALIFYING`、`RETURNED`，可用逗號填多個 |
| `equipmentId` | 設備代碼，完全相符 |
| `departmentCode` | 借用的部門代碼 |
| `page`、`size` | 與設備清單相同 |

申請借用的內容，`purpose` 是 `PRODUCT_DEVELOPMENT`、`PROCESS_DEVELOPMENT`、`EQUIPMENT_VERIFICATION` 或 `PREVENTIVE_MAINTENANCE`：

```json
{
  "equipmentId": "LITHO-01",
  "departmentCode": "RD",
  "purpose": "PROCESS_DEVELOPMENT",
  "reason": "曝光條件實驗",
  "plannedStart": "2026-05-15T01:00:00Z",
  "plannedEnd": "2026-05-15T05:00:00Z"
}
```

`action` 是 `APPROVE`、`REJECT`、`CANCEL`、`START`、`FINISH`、`PASS`、`FAIL`；`REJECT` 與 `FAIL` 必須在 `note` 填寫原因。

`metrics`、`readings`、`wip` 與 `loan-usage` 可以用 `from`、`to` 指定範圍，格式與警報相同；沒有填就是最近 24 小時，最多 31 天，`to` 是未來時間時只算到現在。統計方式：

- 時間依狀態歷史計算，跨越範圍的那一段只算範圍內的部分；四種狀態加起來等於整段時間，沒有紀錄的時間算 `UNKNOWN`。
- `e10`：依 SEMI E10 分類的時間，見 [docs/references.md](docs/references.md)。
- `averageRecoverySeconds`：範圍內開始的停機，到下一次 `RUN` 的平均時間；還沒恢復的不列入。
- `averageAcknowledgeSeconds`：範圍內建立的警報，到有人確認的平均時間；還沒確認的不列入。

目前的狀態不允許操作時回傳 409，例如警報已經被其他人確認。

`liveness` 與 `readiness` 給部署環境直接向後端（8080）檢查，不經過前端對外提供。

錯誤一律以 [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) 的 `application/problem+json` 格式回傳。

## 測試

```bash
./mvnw verify
```

後端的整合測試會用 Testcontainers 啟動暫時的 PostgreSQL 與 Mosquitto。沒有 Docker 的電腦會略過這些測試，結果會顯示 `Skipped`。

## 目前的假設

這些是本專案自行決定的規則，不是工廠標準：

- `UNKNOWN` 只能由系統判定，設備回報 `UNKNOWN` 會被拒收。
- 設備時間最多可以比伺服器快 5 分鐘，超過就拒收；發生時間很早的事件照常保存。
- `sequence` 只要求不是負數，允許不連續。
- 序號與時間都沒有比較新，才算舊事件；只有其中一個較小時仍然採用，避免設備重設序號或校正時鐘後，事件都被當成舊的。
- 從來沒有回報過的設備維持 `UNKNOWN`，不建立失聯警報。
- `ALARM_RAISED`、`ALARM_CLEARED` 只保存為事件，警報由上面的規則建立，避免同一次停機出現兩筆警報。

## 目前的限制

- 所有示範帳號的密碼相同，也沒有變更密碼、帳號管理與職務權限；模擬器的情境不需要登入就能觸發。
- 定期回報、感測數值、批次事件與被拒收的訊息只保留 14 天（`fabpulse.event.retention`），每小時清理一次；狀態、警報、批次的加工紀錄與借用紀錄不會刪除。
- 後端只使用一個副本，因為 MQTT 的 client ID 是固定的。更新版本時新舊兩個會短暫並存、輪流接收，實測 60 秒沒有遺失訊息。
