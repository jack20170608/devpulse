# 07 · 平台与实验接口

[目录](README.md) | [完整端点索引](08-endpoint-index.md)


这些接口大多带 `experimental` tag，适合桌面端/自动化平台，不建议作为稳定集成面。

| 域 | 端点 | 说明 |
|---|---|---|
| 生成 | `/api/experimental/generate/*` | text/image/video/decisions |
| 语音 | `/api/experimental/voice/*` | 模型列表、WebRTC/WebSocket session |
| 自动化 | `/api/experimental/automation/*` | 创建、暂停、恢复、运行 |
| Artifacts | `/api/experimental/artifacts/*` | 产物列表、provider、视图 |
| Blob | `/api/experimental/blob/*` | 二进制对象存取 |
| 浏览器 | `/api/experimental/browser/tunnel` | tunnel |
| 机器 | `/api/experimental/machine/*` | 机器发现、文件 ticket/read/list、更新 |
| 媒体 | `/api/experimental/media/{hash}` | 媒体读取 |
| Push | `/api/experimental/push/*` | 设备/会话推送 |
| Secret | `/api/experimental/secret` | secret 操作 |
| Space | `/api/experimental/space/*` | 协作空间 sync/subscribe/write |
| Job | `/api/experimental/job/*` | 后台任务查询/取消 |
| Usage/Flag/Config | `/api/experimental/usage/limits`、`flag`、`config` | 限额、开关、配置 |
| Migration | `/api/experimental/migration/v1` | V1 迁移 |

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


