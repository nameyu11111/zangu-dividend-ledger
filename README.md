# 攒股收息账本

用来记录持仓、买卖和分红的个人账本。Android 版支持 A 股、港股和美股，网页版保留原有的 A 股记账功能。

[下载 Android 最新版](https://github.com/nameyu11111/zangu-dividend-ledger/releases/latest) · [安全与隐私](SECURITY.md) · [参与贡献](CONTRIBUTING.md)

> 本应用仅供个人学习和记账，无法发送证券交易指令。报价、股息和税费估算可能延迟或有误，请以券商记录和正式公告为准。

## Android v3.0.0

支持 Android 8.0 及以上。升级前请在设置中导出 JSON 备份，再用相同签名的 APK 覆盖安装。请勿为解决签名冲突而卸载仍有账本数据的应用。

| 需求 | 操作 |
| --- | --- |
| 查看不同市场 | 点顶部的 A 股、港股或美股。金额按人民币、港元和美元分别统计，美股支持碎股。 |
| 查看行情时间 | 点顶部的检查时间，查看每只股票的报价时间、延迟和更新状态。前台常规交易时段约每 15 秒检查一次，缺失报价会提前重试。 |
| 批量记账 | 选好市场，进入「持仓 → 截图记账」。一次可选 1 至 10 张，支持同图多笔、长图、逐项校正与重复提示。确认后才入账。 |
| 删除错账 | 在「持仓 → 成交流水」按名称、代码或日期查找记录，点「删除」核对股数和成本变化。确认后永久删除，并重算后续相关交易。 |
| 核对收息 | 在「分红」查看历史、收息日历和预计派息。港美股的实际收款与交易费用按券商记录手填。 |
| 制订计划 | 在「攒股」设置每月收息目标、目标股数与股息率阈值。各市场的目标和预估税率分别保存。 |
| 管理通知 | 点右上角铃铛，选择股息率达标或预计分红提醒。默认隐藏详情，美股夜间提醒需主动开启。 |
| 导出数据 | 「设置」中的 JSON 备份包含全部市场和成交流水，年度税报按当前市场导出 PDF 或 CSV。 |

### 使用边界

- 行情时间按交易所当地时区解析。刷新窗口按常规工作日估算，未单独处理节假日和特别交易日。实际更新频率受数据源、网络及系统调度影响。
- 删除交易时会保留已入账的分红。旧流水没有完整批次或持仓被手动改过时，请按预览核对。无法可靠重算时，只有明确勾选「仅删除流水」才会保留原持仓并移除记录。
- 截图识别适用于支持的两行式成交明细。不同券商版式、跨年日期、同名证券和手续费需要人工核对。选择与截图对应的市场后再导入。
- 账本保存在设备上。截图文字在本机识别。补全代码、查询行情与派息时会把相关名称或代码发往公开数据服务。详见[隐私说明](SECURITY.md)。

## Android 构建

使用 JDK 17 和 Android SDK 35。

```bash
cd android
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Debug APK 输出在 `android/app/build/outputs/apk/debug/app-debug.apk`。

正式签名文件由构建者保管。可在本机创建 `android/keystore.properties`（已被 `.gitignore` 排除），或让构建自动退回 debug 签名。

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

请从本仓库 Releases 下载 APK 和同名 SHA-256 文件，核对哈希值与签名证书。自行编译的安装包通常使用不同的签名，无法直接覆盖正式版。

## License

MIT，详见 [LICENSE](LICENSE)。
