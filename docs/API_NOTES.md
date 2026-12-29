# 飞牛影视 Web API 探测记录

以下接口由 `https://your-server.example.com:5667` 的网页端（`/v/assets/*.js`）逆向并结合实际请求验证得到，客户端 `ApiClient.java` 即按此实现。文档中不包含用户密码。

## 1. 基础信息

- 站点 Origin：`https://your-server.example.com:5667`
- Web 资源前缀：`/v`
- API 前缀：`/v/api/v1`（登录密码接口为 `/v/api/v2`）
- 客户端请求头：
  - `X-Trim-Client: web`
  - `X-Trim-Client-Version: 640`
  - `Authorization: <登录返回的 token>`（原样放入，不加 `Bearer`）
  - `authx: nonce=<6位随机数>&timestamp=<毫秒时间戳>&sign=<md5>`
  - `Content-Type: application/json`（POST）

### 请求签名

```
GET  content = md5( URLDecoder.decode(按 key 排序并 URL 编码后的 query) )
POST content = md5( 实际发送的 JSON 字符串 )
raw          = SIGN_SECRET + "_" + path + "_" + nonce + "_" + timestamp + "_" + content + "_" + SIGN_API_KEY
sign         = md5(raw)
```

其中 `path` 不含 query，`SIGN_SECRET` 与 `SIGN_API_KEY` 来自网页端打包 JS（见 `ApiClient.java`）。GET 没有 query 时 `content = md5("")`。`/v/api/v1/sys/img/*` 和 `/v/api/v1/media/*` 等媒体路径不校验 `authx`，但图片与 HLS 仍校验 `Authorization`。

## 2. 登录

`POST /v/api/v2/user/loginByPassword`

```json
{
  "username": "user",
  "password": "<SHA-256(明文密码) 的小写十六进制>",
  "app_name": "trimemedia-web"
}
```

成功：`{"code":0,"data":{"token":"<32位token>"}}`

错误：
- 密码错误或用户不存在：`code = -15`，`msg = "Password Incorrect"`
- 未登录 / token 失效：`code = -2`，`msg = "Auth Failed"`
- 错误密码请求 `/v/api/v1/user/loginByPassword` 会返回 `code = -1, "Invalid Params"`；网页端在密码接口可用时走 v2。

## 3. 媒体库与目录

| 用途 | 请求 | 说明 |
| --- | --- | --- |
| 用户信息 / 校验 token | `GET /v/api/v1/user/info` | 返回 `username` 等 |
| 服务器信息 | `GET /v/api/v1/server/info` | 返回 `name`、`direct_link_enable` 等 |
| 媒体库列表 | `GET /v/api/v1/mediadb/list` | 返回 `guid`、`title`、`posters` 数组等 |
| 媒体库根目录条目 | `POST /v/api/v1/item/list` | `{"ancestor_guid":"<库guid>","tags":{"type":["Movie","TV","Directory","Video"]},"exclude_grouped_video":1,"sort_type":"Desc","page":1,"page_size":100}` |
| 文件夹 / 剧集子条目 | `POST /v/api/v1/item/list` | `{"parent_guid":"<目录/季 guid>","page":1,"page_size":100}` |

要点：
- 根目录不带 `tags` 时，会把剧集的单集直接平铺出来；带 `tags` 后只返回顶层电影、剧集、文件夹和独立视频（示例库 9 项 vs 607 项）。
- `TV` 条目的 `single_child_guid` 是季的 guid；点击剧集后以该季 guid 作为 `parent_guid` 即可列出单集；`Season` 条目的 `parent_guid` 指向剧集。
- `Directory` 条目使用自身 `guid` 作为下一级 `parent_guid`。
- 每个条目包含 `type`、`title`、`poster`/`posters`/`poster_list`、`can_play`、`duration`、`single_child_guid` 等。
- 分页参数 `page`（从 1 开始）与 `page_size` 生效；`data.total` 为总数。
- 封面地址：`{origin}/v/api/v1/sys/img{posterPath}?w=300`，请求必须携带 `Authorization`，否则返回 `{"code":-2,"msg":"Auth Failed"}`。

## 4. 播放

1. `POST /v/api/v1/play/info`，body `{"item_guid":"<条目guid>"}`  
   返回 `media_guid`、`video_guid`、`audio_guid`、`ts`、`item`（标题、时长、海报、类型等）。对 `Movie`、`Episode`、`Video` 以及 `TV`/`Season` 均可解析到实际可播放媒体。
2. `GET /v/api/v1/stream/list/<guid>`（`guid` 取上一步返回的 `guid`）  
   返回 `files`、`video_streams`、`audio_streams`、`subtitle_streams`；客户端用其 `resolution_type` 和 `channels` 选择转码档位。
3. `POST /v/api/v1/play/play`

```json
{
  "media_guid": "...",
  "video_guid": "...",
  "audio_guid": "...",
  "subtitle_guid": "",
  "video_encoder": "h264",
  "audio_encoder": "aac",
  "resolution": "720p",
  "bitrate": 0,
  "startTimestamp": 0,
  "channels": 2
}
```

成功返回 `data.play_link`，形如 `/v/media/<sessionId>/preset.m3u8`，是 HLS VOD 清单（`#EXTM3U`，TS 分片相对路径 `00000.ts` 等）。清单和分片请求都必须带 `Authorization: <token>`，否则 401/410。

其他实现要点：
- 缺少 `video_encoder`/`audio_encoder` 等字段时可能返回 `code = 1001` 或 `8192`。
- 播放链接是短时效的：如果创建后约 60 秒内没有持续拉流，之后请求分片会返回 HTTP 410；持续播放时服务端会保持会话。客户端在离开播放页较久后恢复播放/拖动进度时会重新调用 `play/info → play/play` 获取新地址，并在播放器收到 410/403/404 时自动刷新地址并从当前位置续播。
- 服务端使用自签名证书（`subject=issuer=O=fnOS, CN=fnOS`，SAN 仅 `DNS:fnOS`）。客户端对自签名单证书采用 TOFU：首次连接记录该主机证书的 SHA-256 指纹，之后指纹变化则拒绝连接；正常 CA 证书仍走系统校验。

## 5. 收藏（账号级，v1.1.0 起）

v1.1.0 起收藏直接读写登录账号在 NAS 上的线上收藏，接口已实测：

| 用途 | 请求 | Body / 说明 |
| --- | --- | --- |
| 收藏列表 | `POST /v/api/v1/favorite/list` | `{}` 或 `{"page":1,"page_size":100}`；返回 `data.total` 与 `data.list`，条目结构与 `/item/list` 相同（含 `guid`、`title`、`type`、`poster`、`is_favorite:1` 等） |
| 收藏 | `PUT /v/api/v1/item/favorite` | `{"item_guid":"<条目guid>"}`；成功 `{"code":0,"data":true}` |
| 取消收藏 | `DELETE /v/api/v1/item/favorite` | `{"item_guid":"<条目guid>"}`；成功 `{"code":0,"data":true}` |
| 单条收藏状态 | `GET /v/api/v1/item/<guid>` | 读取 `data.is_favorite`（0/1） |

实测（使用用户账号，操作后已恢复原状态）：
- 初始 `favorite/list`：`total=19`。
- 对 `a6d6bd8eed4948a3bb67a5eb117dfa58`（`1268413.mp4`）执行 PUT 后：`item.is_favorite=1`、`favorite/list total=20` 且包含该条目；**重新登录得到的新 token（独立会话）**查询 `favorite/list` 同样看到 `total=20` 与该条目，说明收藏状态保存在账号服务端，不是本地或单会话状态。
- 执行 DELETE 后：`item.is_favorite=0`、`total=19`、新会话列表中不再包含该条目。

客户端实现：
- 播放页先 `GET /item/<guid>` 读取 `is_favorite` 显示状态；点击后调用 PUT/DELETE，再读取一次 `is_favorite` 确认，服务端确认后才更新按钮。
- 「我的收藏」每次进入/恢复时调用 `POST /favorite/list` 拉取；列表内取消收藏先调用 DELETE，再重新拉取列表。
- 目录列表的「已收藏」角标也来自 `favorite/list`，不再读取本地状态。
- 旧版 1.0.0 的本地收藏（`feiniu_favorites`）在升级后首次进入主页时尝试逐条 PUT 迁移到账号，全部成功后清空本地旧数据；失败则保留待下次重试。
