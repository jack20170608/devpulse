# 07 · 平台与实验接口

[目录](README.md) | [完整端点索引](08-endpoint-index.md)

这些接口主要服务桌面端、自动化和平台能力。它们带 `experimental` tag，路径/字段/权限可能随版本变化；接入前必须固定 OpenCode 版本。

## 生成与语音

| 域 | 接口 | 说明 |
|---|---|---|
| 文本 | `POST /api/experimental/generate/text` | 无 session 的一次性生成；`/generate` 是 deprecated 兼容路径 |
| 图片/视频 | `/generate/image`、`/generate/video`、`/generate/video/{id}` | 媒体生成与任务查询 |
| decisions | `POST /api/experimental/generate/decisions` | 对输入做 typed predicate/choice/score 判断，无状态 |
| 语音 | `/voice/models`、`/voice/session` | 模型与 WebRTC/WebSocket session |

这些调用通常产生费用或外部请求，默认不应在自动测试里执行。

## 自动化与后台任务

- `/api/experimental/automation`：列表/创建；
- `/{id}/pause|resume|run`：生命周期控制；
- `/api/experimental/job`：后台任务列表；
- `/{id}/cancel`：取消。

Automation 需要调度和权限模型；不要让未审批的 automation 获得工具执行权。

## 产物、Blob、媒体

- `/api/experimental/artifacts`：产物列表/创建；
- `/artifacts/providers`：provider；
- `/artifacts/{id}`、`/{id}/view/*`：读取/展示；
- `/api/experimental/blob`：对象列表/创建；
- `/blob/{id}`、`/content`：元数据和内容；
- `/api/experimental/media/{hash}`：按 hash 读取媒体。

大对象应流式处理，并设置大小上限。

## 机器、浏览器、推送

- `/api/experimental/machine`：机器列表/添加；
- `/machine/{name}`、`/update`：详情/更新；
- `/machine/file/list|read|ticket`：远程文件访问 ticket；
- `/api/experimental/browser/tunnel`：浏览器 tunnel；
- `/api/experimental/push/*`：设备/会话推送设置；
- `/api/experimental/space/*`：共享空间的 sync/subscribe/write/reset。

machine 和 space 涉及跨设备信任边界，必须配合认证和授权。

## Secret / Usage / Flag / Config / Migration

- `/api/experimental/secret`：列出/设置/删除环境 secret；
- `/api/experimental/usage/limits`：限额；
- `/api/experimental/flag`：feature flags；
- `PATCH /api/experimental/config`：全局配置；
- `GET /api/experimental/migration/v1`：V1 迁移状态。

Secret 和全局配置是高权限操作；测试文件默认不执行。

### 端点

| 方法 | 路径 | operationId | 功能 |
|---|---|---|---|
| `POST` | `/api/experimental/generate/text` | `experimental.generate.text` | Generate text |
| `POST` | `/api/experimental/generate` | `experimental.generate.textLegacy` | Generate text (deprecated path) |
| `POST` | `/api/experimental/generate/image` | `experimental.generate.image` | Generate images |
| `POST` | `/api/experimental/generate/video` | `experimental.generate.video.create` | Create a video generation |
| `GET` | `/api/experimental/generate/video/{id}` | `experimental.generate.video.get` | Read a video generation |
| `POST` | `/api/experimental/generate/decisions` | `experimental.generate.decisions` | Generate decisions |
| `GET` | `/api/experimental/voice/models` | `experimental.voice.models` | List voice models |
| `POST` | `/api/experimental/voice/session` | `experimental.voice.session` | Create voice session |
| `GET` | `/api/experimental/skill/{skillID}/file/*` | `experimental.skill.file` | Read skill file |
| `GET` | `/api/experimental/media/{hash}` | `experimental.media.get` | Read media blob |
| `GET` | `/api/experimental/blob` | `experimental.blob.list` | List blobs |
| `POST` | `/api/experimental/blob` | `experimental.blob.create` | Create blob |
| `GET` | `/api/experimental/blob/{blobID}` | `experimental.blob.get` | Get blob |
| `PATCH` | `/api/experimental/blob/{blobID}` | `experimental.blob.update` | Update blob |
| `DELETE` | `/api/experimental/blob/{blobID}` | `experimental.blob.remove` | Delete blob |
| `GET` | `/api/experimental/blob/{blobID}/content` | `experimental.blob.content` | Read blob content |
| `GET` | `/api/experimental/browser/tunnel` | `experimental.browser.tunnel` | Open a browser attachment binary stream tunnel |
| `POST` | `/api/experimental/automation` | `experimental.automation.create` | Create automation |
| `GET` | `/api/experimental/automation` | `experimental.automation.list` | List automations |
| `GET` | `/api/experimental/automation/{automationID}` | `experimental.automation.get` | Get automation |
| `DELETE` | `/api/experimental/automation/{automationID}` | `experimental.automation.delete` | Delete automation |
| `POST` | `/api/experimental/automation/{automationID}/pause` | `experimental.automation.pause` | Pause automation |
| `POST` | `/api/experimental/automation/{automationID}/resume` | `experimental.automation.resume` | Resume automation |
| `POST` | `/api/experimental/automation/{automationID}/run` | `experimental.automation.run` | Run automation now |
| `GET` | `/api/experimental/artifacts/providers` | `experimental.artifacts.providers` | List artifact providers |
| `GET` | `/api/experimental/artifacts` | `experimental.artifacts.list` | List artifacts |
| `POST` | `/api/experimental/artifacts` | `experimental.artifacts.create` | Create artifact |
| `GET` | `/api/experimental/artifacts/{artifactID}` | `experimental.artifacts.get` | Read artifact |
| `PATCH` | `/api/experimental/artifacts/{artifactID}` | `experimental.artifacts.update` | Update artifact |
| `DELETE` | `/api/experimental/artifacts/{artifactID}` | `experimental.artifacts.delete` | Delete artifact |
| `GET` | `/api/experimental/artifacts/{artifactID}/view/*` | `experimental.artifacts.view` | View local artifact |
| `GET` | `/api/experimental/secret` | `experimental.secret.list` | List environment secrets |
| `PUT` | `/api/experimental/secret` | `experimental.secret.set` | Set environment secret |
| `DELETE` | `/api/experimental/secret` | `experimental.secret.remove` | Remove environment secret |
| `GET` | `/api/experimental/job` | `experimental.job.list` | List background jobs |
| `POST` | `/api/experimental/job/{id}/cancel` | `experimental.job.cancel` | Cancel background job |
| `GET` | `/api/experimental/machine/link` | `experimental.machine.link` | Connect a machine |
| `GET` | `/api/experimental/machine` | `experimental.machine.list` | List machines |
| `POST` | `/api/experimental/machine` | `experimental.machine.add` | Add or invite a machine |
| `DELETE` | `/api/experimental/machine/{name}` | `experimental.machine.remove` | Remove a machine |
| `POST` | `/api/experimental/machine/{name}/update` | `experimental.machine.update` | Update a machine's worker |
| `POST` | `/api/experimental/machine/file/ticket` | `experimental.machine.file.ticket` | Create a machine file URL |
| `GET` | `/api/experimental/machine/file/read` | `experimental.machine.file.read` | Read a machine file |
| `GET` | `/api/experimental/machine/file/list` | `experimental.machine.file.list` | List a machine directory |
| `GET` | `/api/experimental/push` | `experimental.push.get` | Get push settings |
| `PUT` | `/api/experimental/push/device/{deviceID}` | `experimental.push.device.register` | Register a phone |
| `DELETE` | `/api/experimental/push/device/{deviceID}` | `experimental.push.device.remove` | Remove a phone |
| `PATCH` | `/api/experimental/push/device/{deviceID}` | `experimental.push.device.update` | Update a phone |
| `PUT` | `/api/experimental/push/device/{deviceID}/session/{sessionID}` | `experimental.push.device.session.set` | Set a phone's session bell |
| `DELETE` | `/api/experimental/push/device/{deviceID}/session/{sessionID}` | `experimental.push.device.session.remove` | Clear a phone's session bell |
| `PUT` | `/api/experimental/push/session/{sessionID}` | `experimental.push.session.set` | Set a session bell |
| `DELETE` | `/api/experimental/push/session/{sessionID}` | `experimental.push.session.remove` | Clear a session bell |
| `PUT` | `/api/experimental/push/settings` | `experimental.push.settings.set` | Pause all notifications |
| `POST` | `/api/experimental/space/write` | `experimental.space.write` | Write values |
| `POST` | `/api/experimental/space/sync` | `experimental.space.sync` | Sync spaces |
| `POST` | `/api/experimental/space/subscribe` | `experimental.space.subscribe` | Subscribe stream |
| `POST` | `/api/experimental/space/unsubscribe` | `experimental.space.unsubscribe` | Unsubscribe stream |
| `POST` | `/api/experimental/space/reset` | `experimental.space.reset` | Reset revisions |
| `GET` | `/api/experimental/migration/v1` | `experimental.migration.v1.status` | Get V1 migration status |
| `GET` | `/api/experimental/usage/limits` | `experimental.usage.limits` | Get usage limits |
| `GET` | `/api/experimental/flag` | `experimental.flag.get` | Get feature flags |
| `PATCH` | `/api/experimental/config` | `experimental.config.update` | Update global configuration |


