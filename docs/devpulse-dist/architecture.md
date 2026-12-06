# 发行模块架构设计 / Distribution module architecture

[中文](#中文) | [English](#english)

## 中文

[架构导航](../architecture.md) | [使用说明](../../devpulse-dist/README.md)

### 模块与产物

`devpulse-dist` 是 `packaging=pom` 的发行模块，仅依赖统一 CLI 产物，不提供 Java 命令入口。Jira CLI 已迁移至独立的 [jira-cli 项目](https://github.com/jack20170608/jira-cli)，不再由本模块发行。

构建通过根 reactor 完成统一 CLI。`prepare-package` 阶段先生成 CLI JAR 的 SHA-256，再由 Assembly 按 `src/assembly/devpulse.xml` 组装发行归档；`package` 阶段生成归档的 SHA-256。归档包含可执行 JAR、Bash 入口、版本及校验文件，版本使用 `${project.version}`。

### 安装与所有权

`install.sh` 从显式指定的 HTTPS、`file://` URL 或本地目录获取所选工具；`--local` 默认使用脚本旁的 `target`，仅在所选工具归档版本唯一时推导版本。Windows/Git Bash/WSL 本地路径在读取前规范化，本地文件直接复制，不通过 curl。安装器校验归档和 JAR，不在用户机器执行 Maven。默认使用用户级安装前缀，升级和卸载只操作所选工具的受管文件，不覆盖不属于安装器的同名入口，不删除项目配置、运行历史或业务数据。

归档和校验文件同源，校验只保证传输完整性，不替代来源信任。启动脚本需要 Bash，JAR 需要 Java 21+。当前没有正式公开发行渠道；命令、安装步骤和本地发行示例统一维护在模块使用说明中。

## English

[Architecture index](../architecture.md) | [Usage](../../devpulse-dist/README.md)

### Module and artifacts

`devpulse-dist` is a `packaging=pom` distribution module that depends only on the unified CLI artifact and provides no Java command entry point. The Jira CLI has moved to the standalone [jira-cli project](https://github.com/jack20170608/jira-cli) and is no longer released by this module.

The root reactor builds the unified CLI. During `prepare-package`, its JAR SHA-256 checksum is generated before Assembly creates an archive using `src/assembly/devpulse.xml`; `package` generates the archive SHA-256 checksum. The archive contains the executable JAR, Bash launcher, version, and checksum files, using `${project.version}`.

### Installation and ownership

`install.sh` retrieves the devpulse archive from an explicit HTTPS address, `file://` URL, or local directory. It defaults to `target` beside the script and infers the version from the available archive. Windows/Git Bash/WSL local paths are normalized before reading; local files are copied directly without curl. The installer checks the archive and JAR without running Maven on the target machine. Installation defaults to a user-level prefix. Upgrades and removal touch only installer-managed files, never overwrite unmanaged launchers, and do not remove project configuration, run history, or business data.

Archives and checksums share a source, so checksums establish transfer integrity rather than source authenticity. The launcher requires Bash and the JAR requires Java 21+. No formal public release channel exists yet. Commands, installation steps, and local-release examples live in the module usage guide.
