# 攒股收息账本

一个面向 A 股攒股收息策略的个人记账工具：记持仓、记分红、算红利税、看攒股进度和被动收入覆盖度。

> **仅用于个人学习与记账研究，不构成投资建议。** 行情来自公开接口，可能延迟或错误；请以券商、交易所公告和实际到账为准。

## 形态

- `android/`：Kotlin + Jetpack Compose + Room，原生 Android App。
- `web/`：单文件 PWA，数据存浏览器 `localStorage`，可直接静态托管。
- 所有账本数据默认只存在本机，不需要服务器、账号或云端同步。

## 功能

- 总览：市值、成本、浮盈亏、今日盈亏、今年/近 12 月收息、年化收息、FIRE 覆盖、持仓结构。
- 持仓：批次、成本、加仓/减仓、手续费、已实现盈亏、持有天数、红利税分档。
- 分红：自动补记、12 个月收息日历、未来 12 个月逐笔预估、明细编辑、红利税、CSV/PDF 年度税报。
- 攒股：月收息目标、目标股数、加仓间隔、进度、股息率阈值提醒、观望列表。
- 数据：东方财富 + 腾讯行情兜底、交易时段每分钟刷新、JSON/CSV 备份、本机数据库。

## Android 构建

环境：JDK 17、Android SDK 35。

```bash
cd android
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Debug APK 输出在 `android/app/build/outputs/apk/debug/app-debug.apk`。

Release 签名信息不放在仓库里：本机创建 `android/keystore.properties`（已被 `.gitignore` 排除），或让构建自动退回 debug 签名。

## Web 运行

`web/index.html` 是单文件应用。可直接打开，也可用任意静态服务器托管：

```bash
cd web
python -m http.server 8080
```

公开部署时不需要 `sharecode`；`manifest.json` 的 `start_url` 已改为 `./index.html`。

## 数据与隐私

- 不包含任何真实持仓、分红、账号、设备标识或访问码。
- 导出的 JSON/CSV/PDF 可能包含真实账本，请勿提交到公开仓库。
- 详细安全说明见 [SECURITY.md](SECURITY.md)，参与贡献见 [CONTRIBUTING.md](CONTRIBUTING.md)。

## 维护与贡献

- 每次优化前先检查 Fork/PR：`pwsh ./scripts/check-forks.ps1`。
- 维护流程见 [MAINTAINING.md](MAINTAINING.md)。
- 被采纳的贡献登记在 [CONTRIBUTORS.md](CONTRIBUTORS.md)。

## 下载校验

只信任本仓库 Releases 或从本仓库源码自行构建的版本。下载 APK 后请自行校验 SHA-256 和签名证书；第三方转发的安装包不受维护者控制。

## License

MIT，详见 [LICENSE](LICENSE)。
