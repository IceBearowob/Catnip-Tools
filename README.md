# Catnip Tools

貓草旗下伺服器非官方輔助模組owob（Minecraft 26.3 Fabric 客戶端限定）

## 支援伺服器

僅在以下貓草旗下伺服器及其子網域節點（例如 `cloudflare.catbud.net`）啟用：
- **貓芽**：`catbud.net`、`*.catbud.net`
- **貓域**：`catrealm.net`、`*.catrealm.net`

## 目前功能

### 知識引導 Title／Subtitle 轉顯示聊天欄
- 於貓芽／貓域進入「知識引導」模式時，保留原畫面 Title／Subtitle 顯示，並自動將問答內容同步複製到聊天欄（已自動過濾資源包圖片用的 PUA 字元並去重）。
- 支援「進入知識指導中」／「離開知識指導中」精確進出偵測，並於切換世界或斷線時自動重設。

## 客戶端指令

支援 `/catniptools` 與縮寫 `/ctools`：
- `/ctools knowledge toggle`：開關知識引導轉聊天欄功能
- `/ctools knowledge status`：查看目前辨識的伺服器與模式狀態
- `/ctools knowledge debug`：開關除錯訊息（顯示 Title 與世界切換記錄）
