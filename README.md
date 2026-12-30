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
| Milestone 3 | 設備狀態、警報流程、失聯偵測 | 未開始 |
| Milestone 4 | 儀表板、設備列表、設備詳細頁、警報中心（fab-pulse） | 未開始 |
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

無法處理的訊息存進 `rejected_message` 並註明原因，不影響後面的訊息。

後端存檔成功後才向 Broker 確認（QoS 1）。資料庫中斷或後端重啟時，訊息留在 Broker，恢復後再處理；因此可能收到重送的訊息，由去重處理。Broker 最多為後端保留 1 小時、10,000 筆。

## 啟動

需要 Java 21、PostgreSQL 16 以上與 MQTT Broker（Mosquitto 2.1）。

### 1. 建立資料庫

執行一次 [`fabpulse.sql`](fabpulse.sql)，建立空的資料庫 `fabpulse`：

```bash
psql -U postgres -f fabpulse.sql
```

資料表與假資料不用手動建立，後端啟動時會自動執行：

| 路徑 | 內容 |
|---|---|
| `src/main/resources/db/migration/` | 資料表與 8 台虛構設備 |
| `src/main/resources/db/demo/` | 展示用的假資料：最近 7 天的狀態歷史、事件與警報 |

假資料只在資料庫還沒有任何事件時寫入，時間以第一次啟動當下往回推算。想要重新產生，照 `fabpulse.sql` 最後的說明刪除資料庫再重建。

已經執行過的 `V` 開頭檔案不能修改，要改資料表就新增下一個版本，否則啟動時會檢查失敗。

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
| GET | `/api/v1/equipment/{equipmentId}/events` | 設備事件，最新發生的在前；可用 `page`、`size` |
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

## 目前的限制

- 設備的 `currentStatus` 都是 `UNKNOWN`，要到 Milestone 3 才會依事件更新。
- 事件與被拒收的訊息會一直累積，還沒有自動清理。
- 同一時間只能執行一個後端，因為 MQTT 的 client ID 是固定的。
