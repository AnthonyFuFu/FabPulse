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
| Milestone 5 | SSE 即時更新、Prometheus、Grafana | 未開始 |
| Milestone 6 | Kubernetes 部署與故障演練 | 未開始 |

## 使用技術

| 項目 | 版本 |
|---|---|
| 後端 | Java 21、Spring Boot 4.2.1 |
| 資料庫 | PostgreSQL 18，資料表由 Flyway 管理 |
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

第 3 到 6 步在同一個交易完成，並鎖住這台設備，不會只做到一半。

無法處理的訊息存進 `rejected_message` 並註明原因，不影響後面的訊息。

後端存檔成功後才向 Broker 確認（QoS 1）。資料庫中斷或後端重啟時，訊息留在 Broker，恢復後再處理；因此可能收到重送的訊息，由去重處理。Broker 最多為後端保留 1 小時、10,000 筆。

### 警報規則

| 警報 | 嚴重程度 | 建立條件 | 解除方式 |
|---|---|---|---|
| `EQUIPMENT_DOWN` 停機 | CRITICAL | 設備進入 DOWN | 設備恢復後由人員解除 |
| `EQUIPMENT_OFFLINE` 失聯 | MAJOR | 超過 30 秒沒有回報，狀態改為 `UNKNOWN` | 恢復回報後自動解除 |
| `EVENT_DELAYED` 延遲 | MINOR | 事件發生後超過 1 分鐘才送達 | 由人員解除 |
| `STATUS_FLAPPING` 頻繁切換 | MAJOR | 5 分鐘內在 RUN 與 DOWN 之間切換 6 次 | 由人員解除 |

- 處理順序是 `OPEN → ACKNOWLEDGED → RESOLVED`，要先確認才能解除；設備還沒恢復時不能解除停機警報。
- 同一台設備的同一種警報解除之前，不會重複建立，由資料庫的唯一索引保證。
- 後端、Broker 或資料庫中斷時不檢查失聯；恢復接收後再等 30 秒才開始判斷，避免誤報。
- 門檻在 `application.yml` 的 `fabpulse.alarm`。

## 啟動

需要 Java 21、PostgreSQL 16 以上與 MQTT Broker（Mosquitto 2.1）。

### 1. 建立資料庫

執行一次 [`fabpulse.sql`](fabpulse.sql)，依序建立資料庫、資料表、8 台虛構設備，以及最近 7 天的假資料：

```bash
psql -U postgres -f fabpulse.sql
```

用 pgAdmin 或 DBeaver 時，照檔案開頭的說明分兩步執行。

只建立空的資料庫 `fabpulse` 也可以，後端第一次啟動時會由 Flyway 自動建立同樣的內容（`src/main/resources/db/`）。已經用 `fabpulse.sql` 建好的資料庫，Flyway 不會重複建立。

假資料的時間以建立當下往回推算。想要重新產生，照 `fabpulse.sql` 開頭的說明刪除資料庫再執行一次。

修改資料表時：

1. 新增下一個版本的 `V` 檔案；已經執行過的 `V` 檔案不能修改，否則啟動時會檢查失敗。
2. 把同樣的內容加進 `fabpulse.sql`，並把 `application.yml` 的 `baseline-version` 改成新的版本。

### 2. 選擇環境

在 `application.yml` 的 `spring.profiles.active` 改成這台電腦的名稱，或設定環境變數 `SPRING_PROFILES_ACTIVE`：

| 環境 | 資料庫 |
|---|---|
| `local`（預設）、`r5-2600-windows`、`r5-2600-wsl`、`i5-10400f-windows`、`hx370-windows`、`mac` | 自己安裝的 PostgreSQL，`localhost:5432` |
| `docker` | 由 Docker Compose 啟動，`localhost:5433`，不需要執行 `fabpulse.sql` |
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
| GET | `/api/v1/dashboard` | 總覽頁的摘要：設備狀態、警報數、最近的狀態變化、最近 1 小時的訊息狀況 |
| GET | `/api/v1/alarms` | 警報清單，最新的在前 |
| GET | `/api/v1/alarms/{alarmId}` | 單一警報 |
| POST | `/api/v1/alarms/{alarmId}/acknowledge` | 確認處理，內容為 `{"acknowledgedBy": "operator-01"}` |
| POST | `/api/v1/alarms/{alarmId}/resolve` | 解除，內容為 `{"resolvedBy": "operator-01", "resolutionNote": "處理說明"}` |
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
| `alarmType` | 上面警報規則表的四種 |
| `from`、`to` | 建立時間的範圍，例如 `2026-05-15T00:00:00Z`；包含 `from`，不包含 `to` |
| `page`、`size` | 與設備清單相同 |

`metrics` 與 `readings` 可以用 `from`、`to` 指定範圍，格式與警報相同；沒有填就是最近 24 小時，最多 31 天，`to` 是未來時間時只算到現在。統計方式：

- 時間依狀態歷史計算，跨越範圍的那一段只算範圍內的部分；四種狀態加起來等於整段時間，沒有紀錄的時間算 `UNKNOWN`。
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
- `ALARM_RAISED`、`ALARM_CLEARED` 只保存為事件，警報由上面的四種規則建立，避免同一次停機出現兩筆警報。

## 目前的限制

- 還沒有登入功能，確認與解除警報的人員名稱由請求提供，沒有驗證身分。
- 事件與被拒收的訊息會一直累積，還沒有自動清理。
- 同一時間只能執行一個後端，因為 MQTT 的 client ID 是固定的。
