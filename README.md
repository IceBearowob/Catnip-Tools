# Catnip Tools

貓草旗下伺服器非官方輔助模組owob（Minecraft 26.3 Fabric 客戶端限定）

## 支援伺服器

僅在以下貓草旗下伺服器及其子網域節點（例如 `cloudflare.catbud.net`）啟用：
- **貓芽**：`catbud.net`、`*.catbud.net`
- **貓域**：`catrealm.net`、`*.catrealm.net`

## 目前功能

### `/to by <玩家>` 公傳點離線補全（Command Suggestion）
- 於貓芽／貓域輸入 `/to by <玩家>` 時，自動從官方 API（`https://api.catrealm.net/publics` / `https://api.catbud.net/publics`）非同步取得活躍公傳點名單並快取。
- 將線下玩家的公傳點一併合併進指令補全選單與幽靈提示中（與伺服器回傳的線上玩家去重，並支援基岩版前綴 `.` 與部分子字串匹配），即使線下玩家也可直接補全傳送。

## 客戶端指令

支援 `/catniptools` 與縮寫 `/ctools`：
- `/ctools public toggle`：開關 `/to by` 公傳點離線補全功能
- `/ctools public refresh`：立即重新抓取活躍公傳點清單
- `/ctools public status`（或 `/ctools status`）：查看目前辨識的伺服器、快取數量與更新時間
