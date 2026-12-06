# devpulse 发行与安装 / devpulse distribution and installation

[中文](#中文) | [English](#english)

## 中文

[项目首页](../readme.MD)

### 构建发行包

使用 JDK 21+、Maven 和 Bash（Windows 使用 Git Bash），在仓库根目录运行：

```bash
bash build.sh dist
```

发行包位于 `devpulse-dist/target/devpulse-<版本>.tar.gz`，旁边有 SHA-256 校验文件。归档包含 `devpulse.jar`、`bin/devpulse`、版本信息和 JAR 校验文件。当前尚未配置公开下载渠道。

### 安装、升级与卸载

`install.sh` 默认从脚本旁的 `target` 目录安装最高版本；也可指定版本。默认安装到 `$HOME/.local`，不需要管理员权限。

```bash
bash devpulse-dist/install.sh devpulse
bash devpulse-dist/install.sh devpulse --version 0.1.0
export PATH="$HOME/.local/bin:$PATH"
devpulse --help
```

通过 `--base-url` 可指定 HTTPS 地址、`file://` URL 或本地目录；脚本会验证归档与 JAR 的 SHA-256，不会在目标机器运行 Maven。卸载只移除安装器管理的 devpulse 文件：

```bash
bash devpulse-dist/install.sh --uninstall --tool devpulse
```

运行需要 Java 21+，启动脚本需要 Bash。Jira CLI 已迁移至独立的 [jira-cli 项目](https://github.com/jack20170608/jira-cli)，不再由本仓库构建或发行。

[发行模块架构](../docs/devpulse-dist/architecture.md)

## English

[Project home](../readme.MD)

### Build the release archive

With JDK 21+, Maven, and Bash (use Git Bash on Windows), run this from the repository root:

```bash
bash build.sh dist
```

The archive is `devpulse-dist/target/devpulse-<version>.tar.gz`, accompanied by its SHA-256 checksum. It contains `devpulse.jar`, `bin/devpulse`, version information, and a JAR checksum. No public download channel is configured yet.

### Install, upgrade, and uninstall

By default, `install.sh` installs the highest version found in the `target` directory beside the script; a version can also be selected explicitly. Installation defaults to `$HOME/.local` and does not require administrator access.

```bash
bash devpulse-dist/install.sh devpulse
bash devpulse-dist/install.sh devpulse --version 0.1.0
export PATH="$HOME/.local/bin:$PATH"
devpulse --help
```

Use `--base-url` to select an HTTPS address, `file://` URL, or local directory. The script verifies the archive and JAR SHA-256 checksums and does not run Maven on the target machine. Uninstall removes only installer-managed devpulse files:

```bash
bash devpulse-dist/install.sh --uninstall --tool devpulse
```

Running requires Java 21+; the launcher requires Bash. The Jira CLI has moved to the standalone [jira-cli project](https://github.com/jack20170608/jira-cli) and is no longer built or released from this repository.

[Distribution module architecture](../docs/devpulse-dist/architecture.md)
