# Catnip Tools

貓草旗下伺服器非官方輔助模組owob（Minecraft 26.3 Fabric 客戶端限定）

## 支援伺服器

僅在以下貓草旗下伺服器及其子網域節點（例如 `cloudflare.catbud.net`、`test.catrealm.net`、`cloudflare.test.catrealm.net`）啟用：
- **貓芽**：`catbud.net`、`*.catbud.net`
- **貓域**：`catrealm.net`、`*.catrealm.net`

## 目前功能

### `/to by <玩家>` 公傳點離線補全（Command Suggestion）
- 於貓芽／貓域輸入 `/to by <玩家>` 時，自動依目前所在環境從官方 API 取得活躍公傳點名單並快取：
  - 正式服：`https://api.catbud.net/publics` / `https://api.catrealm.net/publics`
  - 測試服（透過 Tab 補丁「試驗」偵測，未收到 Tab 前亦支援 `*.test.catrealm.net` 初始判斷）：`https://test-api.catbud.net/publics` / `https://test-api.catrealm.net/publics`
- 將線下玩家的公傳點一併合併進指令補全選單與幽靈提示中（與伺服器回傳的線上玩家去重，並支援基岩版前綴 `.` 與部分子字串匹配），即使線下玩家也可直接補全傳送。

### 聊天 Log 圖片預覽與頭像淨化
- 僅影響寫入 `latest.log` 的聊天紀錄（遊戲內聊天室顯示與點擊互動完全不變）。
- 自動移除聊天時間戳與名字內的特殊字體頭像亂碼，整理為 `[頻道] <ID>` 或 `[頻道] <暱稱(ID)> 訊息`（支援 `[^]`/`[!]`/`[@]`/`[#]`/`[$]`/`[M]` 頻道辨識，並依伺服器原樣保留顯示順序）。
- 將遊戲內圖片預覽的大段特殊字體字元折疊替換為 `[圖片]`（若圖片元件附帶網址 `ClickEvent` 且未出現於文字中，則顯示 `[圖片: <URL>]`）。

## 客戶端指令

支援 `/catniptools` 與縮寫 `/ctools`：
- `/ctools public toggle`：開關 `/to by` 公傳點離線補全功能
- `/ctools public refresh`：立即重新抓取活躍公傳點清單
- `/ctools public status`（或 `/ctools status`）：查看目前辨識的伺服器、快取數量與更新時間
- `/ctools log toggle`：開關聊天 Log 圖片／頭像淨化功能
- `/ctools log status`：查看聊天 Log 淨化與伺服器狀態
- `/ctools log debug`：開關聊天 Log 原始 `Component` 結構除錯紀錄（寫入 `latest.log`）
