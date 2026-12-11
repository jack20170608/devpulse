# 08 · 完整端点索引

[目录](README.md) | [完整端点索引](08-endpoint-index.md)


共 212 个 operation。按功能分组列出，便于检索；每组的详细语义见对应文档。

## 分组统计

| 分组 | path 数 | operation 数 |
|---|---:|---:|
| server | 11 | 12 |
| sessions | 29 | 35 |
| events | 13 | 15 |
| permissions | 6 | 8 |
| files | 18 | 26 |
| vcs | 8 | 10 |
| catalog | 13 | 13 |
| integrations | 26 | 31 |
| platform | 47 | 62 |

### server

| 方法 | 路径 | operationId | 功能 |
|---|---|---|---|
| `GET` | `/api/info` | `server.info` | Get server info |
| `POST` | `/api/pair` | `server.pair` | Create pairing code |
| `GET` | `/auth/connect/{code}` | `server.connect` | Redeem pairing code |
| `GET` | `/api/location` | `location.get` | Get location |
| `POST` | `/api/location/reload` | `location.reload` | Reload configuration |
| `POST` | `/api/rpc/{rpcID}/{method}` | `rpc.call` | Call a plugin RPC |
| `GET` | `/api/reference` | `reference.list` | List references |
| `POST` | `/api/debug/heap-dump` | `debug.heapDump` | Write a heap snapshot |
| `GET` | `/api/debug/location` | `debug.location.list` | List loaded locations |
| `DELETE` | `/api/debug/location` | `debug.location.evict` | Evict a loaded location |
| `GET` | `/api/config` | `config.get` | Get configuration |
| `GET` | `/api/config/shell` | `config.shells` | List available shells |

### sessions

| 方法 | 路径 | operationId | 功能 |
|---|---|---|---|
| `GET` | `/api/session` | `session.list` | List sessions |
| `POST` | `/api/session` | `session.create` | Create session |
| `GET` | `/api/session/active` | `session.active` | List active sessions |
| `GET` | `/api/session/{sessionID}` | `session.get` | Get session |
| `DELETE` | `/api/session/{sessionID}` | `session.remove` | Delete session |
| `PATCH` | `/api/session/{sessionID}` | `session.update` | Update session |
| `POST` | `/api/session/{sessionID}/fork` | `session.fork` | Fork session |
| `POST` | `/api/session/{sessionID}/agent` | `session.switchAgent` | Switch session agent |
| `POST` | `/api/session/{sessionID}/model` | `session.switchModel` | Switch session model |
| `POST` | `/api/session/{sessionID}/move` | `session.move` | Move session |
| `POST` | `/api/session/{sessionID}/prompt` | `session.prompt` | Send message |
| `POST` | `/api/session/{sessionID}/command` | `session.command` | Run command |
| `POST` | `/api/session/{sessionID}/synthetic` | `session.synthetic` | Add synthetic message |
| `POST` | `/api/session/{sessionID}/shell` | `session.shell` | Run shell command |
| `POST` | `/api/session/{sessionID}/compact` | `session.compact` | Compact session |
| `POST` | `/api/session/{sessionID}/revert/stage` | `session.revert.stage` | Stage session revert |
| `DELETE` | `/api/session/{sessionID}/revert` | `session.revert.clear` | Clear staged revert |
| `POST` | `/api/session/{sessionID}/revert/commit` | `session.revert.commit` | Commit staged revert |
| `GET` | `/api/session/{sessionID}/context` | `session.context` | Get session context |
| `GET` | `/api/session/{sessionID}/diff` | `session.diff` | Diff session turns |
| `GET` | `/api/session/{sessionID}/inbox` | `session.inbox.list` | List session inbox |
| `DELETE` | `/api/session/{sessionID}/inbox/{inboxID}` | `session.inbox.cancel` | Cancel inbox input |
| `PATCH` | `/api/session/{sessionID}/inbox/{inboxID}` | `session.inbox.update` | Update inbox item |
| `POST` | `/api/session/{sessionID}/generate` | `session.generate` | Generate text from session context |
| `POST` | `/api/session/{sessionID}/interrupt` | `session.interrupt` | Interrupt session execution |
| `POST` | `/api/session/{sessionID}/background` | `session.background` | Background blocking session tools |
| `GET` | `/api/session/{sessionID}/message/{messageID}` | `session.message.get` | Get session message |
| `GET` | `/api/session/{sessionID}/form` | `session.form.list` | List session forms |
| `POST` | `/api/session/{sessionID}/form` | `session.form.create` | Create session form |
| `GET` | `/api/session/{sessionID}/form/{formID}` | `session.form.get` | Get session form |
| `DELETE` | `/api/session/{sessionID}/form/{formID}` | `session.form.cancel` | Cancel form |
| `POST` | `/api/session/{sessionID}/form/{formID}/reply` | `session.form.reply` | Reply to form |
| `PUT` | `/api/session/{sessionID}/environment` | `session.environment` | Set session environment |
| `POST` | `/api/session/{sessionID}/view` | `session.view` | View session |
| `GET` | `/api/session/{sessionID}/message` | `session.message.list` | Get session messages |

### events

| 方法 | 路径 | operationId | 功能 |
|---|---|---|---|
| `GET` | `/api/experimental/session/stats` | `experimental.session.stats` | Get session statistics |
| `POST` | `/api/experimental/session/import` | `experimental.session.import` | Import session |
| `GET` | `/api/experimental/session/{sessionID}/export` | `experimental.session.export` | Export session |
| `POST` | `/api/experimental/session/{sessionID}/skill` | `experimental.session.skill` | Activate skill |
| `POST` | `/api/experimental/session/{sessionID}/wait` | `experimental.session.wait` | Wait for session |
| `GET` | `/api/experimental/session/{sessionID}/context/usage` | `experimental.session.contextUsage` | Get session context usage |
| `GET` | `/api/experimental/session/{sessionID}/context/raw` | `experimental.session.contextRaw` | Get ordered raw session context index |
| `GET` | `/api/experimental/session/{sessionID}/instructions/entries` | `experimental.session.instructions.entry.list` | List instruction entries |
| `PUT` | `/api/experimental/session/{sessionID}/instructions/entries/{key}` | `experimental.session.instructions.entry.put` | Put instruction entry |
| `DELETE` | `/api/experimental/session/{sessionID}/instructions/entries/{key}` | `experimental.session.instructions.entry.remove` | Remove instruction entry |
| `GET` | `/api/experimental/session/{sessionID}/log` | `experimental.session.log` | Read the session log |
| `GET` | `/api/event` | `event.subscribe` | Subscribe to events |
| `GET` | `/api/experimental/session/{sessionID}/terminal/read` | `experimental.persistentPty.read` | Read the session's most recently controlled terminal |
| `GET` | `/api/experimental/session/{sessionID}/terminal` | `experimental.persistentPty.list` | experimental.persistentPty.list |
| `POST` | `/api/experimental/session/{sessionID}/terminal` | `experimental.persistentPty.create` | experimental.persistentPty.create |

### permissions

| 方法 | 路径 | operationId | 功能 |
|---|---|---|---|
| `GET` | `/api/permission/request` | `permission.request.list` | List pending permission requests |
| `GET` | `/api/permission/saved` | `permission.saved.list` | List saved permissions |
| `PATCH` | `/api/permission/saved/{id}` | `permission.saved.update` | Update saved permission |
| `DELETE` | `/api/permission/saved/{id}` | `permission.saved.remove` | Remove saved permission |
| `POST` | `/api/session/{sessionID}/permission` | `session.permission.create` | Create permission request |
| `GET` | `/api/session/{sessionID}/permission` | `session.permission.list` | List session permission requests |
| `GET` | `/api/session/{sessionID}/permission/{requestID}` | `session.permission.get` | Get permission request |
| `POST` | `/api/session/{sessionID}/permission/{requestID}/reply` | `session.permission.reply` | Reply to pending permission request |

### files

| 方法 | 路径 | operationId | 功能 |
|---|---|---|---|
| `GET` | `/api/fs/read/*` | `fs.read` | Read file |
| `GET` | `/api/fs/list` | `fs.list` | List directory |
| `GET` | `/api/fs/find` | `fs.find` | Find files |
| `POST` | `/api/experimental/fs/write` | `experimental.fs.write` | Write file |
| `POST` | `/api/experimental/fs/watch` | `experimental.fs.watch` | Watch file |
| `DELETE` | `/api/experimental/fs/watch` | `experimental.fs.unwatch` | Unwatch file |
| `GET` | `/api/pty` | `pty.list` | List PTY sessions |
| `POST` | `/api/pty` | `pty.create` | Create PTY session |
| `GET` | `/api/pty/{ptyID}` | `pty.get` | Get PTY session |
| `PUT` | `/api/pty/{ptyID}` | `pty.update` | Update PTY session |
| `DELETE` | `/api/pty/{ptyID}` | `pty.remove` | Remove PTY session |
| `POST` | `/api/pty/{ptyID}/connect-token` | `pty.connect.token` | Create PTY WebSocket token |
| `GET` | `/api/pty/{ptyID}/connect` | `pty.connect` | Connect to PTY session |
| `POST` | `/api/experimental/persistent-pty/shutdown` | `experimental.persistentPty.shutdown` | experimental.persistentPty.shutdown |
| `POST` | `/api/experimental/persistent-pty/handoff` | `experimental.persistentPty.handoff` | experimental.persistentPty.handoff |
| `GET` | `/api/experimental/persistent-pty/{ptyID}` | `experimental.persistentPty.get` | experimental.persistentPty.get |
| `PUT` | `/api/experimental/persistent-pty/{ptyID}` | `experimental.persistentPty.update` | Resize when size is present and rename when title is present; a null title clears the user title so the shell's title shows again. Renaming fails with 501 while the terminal service predates renaming. |
| `DELETE` | `/api/experimental/persistent-pty/{ptyID}` | `experimental.persistentPty.remove` | experimental.persistentPty.remove |
| `GET` | `/api/experimental/persistent-pty/{ptyID}/snapshot` | `experimental.persistentPty.snapshot` | experimental.persistentPty.snapshot |
| `POST` | `/api/experimental/persistent-pty/{ptyID}/connect-token` | `experimental.persistentPty.connectToken` | experimental.persistentPty.connectToken |
| `GET` | `/api/experimental/persistent-pty/{ptyID}/connect` | `experimental.persistentPty.connect` | Connect to a persistent PTY |
| `GET` | `/api/shell` | `shell.list` | List running shell commands |
| `POST` | `/api/shell` | `shell.create` | Run shell command |
| `GET` | `/api/shell/{id}` | `shell.get` | Get shell command |
| `DELETE` | `/api/shell/{id}` | `shell.remove` | Remove shell command |
| `GET` | `/api/shell/{id}/output` | `shell.output` | Read shell output |

### vcs

| 方法 | 路径 | operationId | 功能 |
|---|---|---|---|
| `GET` | `/api/worktree` | `worktree.list` | List worktrees |
| `POST` | `/api/worktree` | `worktree.create` | Create worktree |
| `DELETE` | `/api/worktree` | `worktree.remove` | Remove worktree |
| `POST` | `/api/worktree/refresh` | `worktree.refresh` | Refresh worktrees |
| `POST` | `/api/vcs/init` | `vcs.init` | Initialize VCS repository |
| `GET` | `/api/vcs` | `vcs.get` | VCS info |
| `GET` | `/api/vcs/base` | `vcs.base` | VCS review base |
| `GET` | `/api/vcs/status` | `vcs.status` | VCS status |
| `GET` | `/api/vcs/branch` | `vcs.branch.list` | VCS branches |
| `GET` | `/api/vcs/diff` | `vcs.diff` | VCS diff |

### catalog

| 方法 | 路径 | operationId | 功能 |
|---|---|---|---|
| `GET` | `/api/agent` | `agent.list` | List agents |
| `GET` | `/api/agent/{agentID}` | `agent.get` | Get agent |
| `GET` | `/api/model` | `model.list` | List models |
| `GET` | `/api/model/default` | `model.default` | Get default model |
| `GET` | `/api/provider` | `provider.list` | List providers |
| `GET` | `/api/provider/{providerID}` | `provider.get` | Get provider |
| `GET` | `/api/project` | `project.list` | List projects |
| `PATCH` | `/api/project/{projectID}` | `project.update` | Update project |
| `GET` | `/api/form` | `form.list` | List pending forms |
| `GET` | `/api/command` | `command.list` | List commands |
| `GET` | `/api/skill` | `skill.list` | List skills |
| `GET` | `/api/websearch/provider` | `websearch.providers` | List web search providers |
| `POST` | `/api/websearch` | `websearch.query` | Search the web |

### integrations

| 方法 | 路径 | operationId | 功能 |
|---|---|---|---|
| `GET` | `/api/plugin` | `plugin.list` | List plugins |
| `GET` | `/api/plugin/gui` | `plugin.gui` | Read plugin GUI bundle |
| `POST` | `/api/plugin/check` | `plugin.check` | Check plugin updates |
| `POST` | `/api/plugin/update` | `plugin.update` | Update plugins |
| `GET` | `/api/integration` | `integration.list` | List integrations |
| `GET` | `/api/integration/{integrationID}` | `integration.get` | Get integration |
| `POST` | `/api/experimental/integration/wellknown` | `experimental.integration.wellknown.add` | Add wellknown integration |
| `POST` | `/api/integration/{integrationID}/connect/key` | `integration.connect.key` | Connect with key |
| `POST` | `/api/integration/{integrationID}/connect/external` | `integration.connect.external` | Connect with external credentials |
| `POST` | `/api/integration/{integrationID}/connect/oauth` | `integration.oauth.connect` | Begin OAuth connection |
| `GET` | `/api/integration/{integrationID}/connect/oauth/{attemptID}` | `integration.oauth.status` | Get OAuth attempt status |
| `DELETE` | `/api/integration/{integrationID}/connect/oauth/{attemptID}` | `integration.oauth.cancel` | Cancel OAuth connection |
| `POST` | `/api/integration/{integrationID}/connect/oauth/{attemptID}/complete` | `integration.oauth.complete` | Complete OAuth connection |
| `POST` | `/api/integration/{integrationID}/connect/command` | `integration.command.connect` | Begin command connection |
| `GET` | `/api/integration/{integrationID}/connect/command/{attemptID}` | `integration.command.status` | Get command attempt status |
| `DELETE` | `/api/integration/{integrationID}/connect/command/{attemptID}` | `integration.command.cancel` | Cancel command connection |
| `GET` | `/api/mcp` | `mcp.list` | List MCP servers |
| `PUT` | `/api/experimental/mcp/{server}` | `experimental.mcp.add` | Add MCP server |
| `DELETE` | `/api/experimental/mcp/{server}` | `experimental.mcp.remove` | Remove MCP server |
| `POST` | `/api/experimental/mcp/{server}/connect` | `experimental.mcp.connect` | Connect MCP server |
| `POST` | `/api/experimental/mcp/{server}/disconnect` | `experimental.mcp.disconnect` | Disconnect MCP server |
| `GET` | `/api/mcp/resource` | `mcp.resource.catalog` | List MCP resources |
| `POST` | `/api/experimental/mcp/{server}/app/resource` | `experimental.mcp.app.resource` | Read MCP App resource |
| `POST` | `/api/experimental/mcp/{server}/app/call` | `experimental.mcp.app.call` | Call MCP tool from an MCP App |
| `POST` | `/api/experimental/client-mcp/token` | `experimental.mcp.client.token` | Create client MCP WebSocket token |
| `GET` | `/api/experimental/client-mcp` | `experimental.mcp.client` | Attach client MCP server |
| `GET` | `/api/credential` | `credential.list` | List credentials |
| `POST` | `/api/credential` | `credential.create` | Create credential |
| `PATCH` | `/api/credential/{credentialID}` | `credential.update` | Update credential |
| `DELETE` | `/api/credential/{credentialID}` | `credential.remove` | Remove credential |
| `POST` | `/api/credential/{credentialID}/activate` | `credential.activate` | Activate credential |

### platform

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


