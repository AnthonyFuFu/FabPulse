-- FabPulse 資料庫（PostgreSQL 16 以上）
--
-- 第一次使用只要執行這一份，建立空的資料庫：
--     psql -U postgres -f fabpulse.sql
-- 用 pgAdmin 時，在 postgres 資料庫開啟 Query Tool，執行下面的 CREATE DATABASE。
--
-- 資料表與假資料不用手動建立，後端啟動時由 Flyway 依序執行：
--     src/main/resources/db/migration/   資料表與 8 台設備
--     src/main/resources/db/demo/        展示用的假資料（最近 7 天的事件、狀態歷史與警報）

CREATE DATABASE fabpulse ENCODING 'UTF8' TEMPLATE template0;

-- 想清空重來時，先停止後端，再執行下面這行（會刪除全部資料），然後重新執行上面的 CREATE DATABASE：
-- DROP DATABASE fabpulse;
