# 参与贡献 / Contributing

本项目是个人学习与记账研究项目，欢迎通过 **Fork → Pull Request** 提交改进。

## 分支与权限

- `main` 保持只读主线，不直接给陌生人 write 权限。
- 贡献者请 Fork 后在自己的分支修改，再提交 PR。
- 维护者没有精力逐条审核时，PR 可以保持未合并；贡献者可以在自己的 Fork 中继续维护和发布，但**不代表官方版本**。
- 官方 Release 只从受保护的主线或 CI 构建，并附带 SHA-256 与签名指纹。

## 提交前自检

1. 运行构建与测试：

```bash
cd android
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

2. 不提交以下内容：
   - `*.jks`、`*.keystore`、`keystore.properties`、`local.properties`；
   - 真实数据库、`_dbbak/`、`_z*.db`、备份 JSON/CSV/PDF；
   - 真实持仓、分红、账号、设备标识、访问码、截图；
   - 来源不明的二进制或依赖。

3. 涉及网络、导出、文件、通知、权限的改动，请在 PR 中说明：
   - 数据流向；
   - 新增权限/依赖；
   - 失败与回滚方式；
   - 你实际做过的验证。

## PR 约定

- 一个 PR 只做一件事，描述改动目的、影响范围和验证结果。
- 不要 reformat 无关文件，不要顺手改业务口径。
- 安全相关改动优先走私密 Security Advisory，不要在公开 PR 里贴敏感数据。

## 署名

被采纳的代码、文档、设计思路、测试或数据口径修正，会登记到 [CONTRIBUTORS.md](CONTRIBUTORS.md)；提交信息使用 `Contributed-by: @handle` 或 `Co-authored-by:`。

## 免责声明

提交贡献即表示你同意：本项目仅用于学习与个人记账研究，不构成投资建议；贡献者需自行确保提交内容不包含敏感信息，并自行承担其改动的安全与合规责任。
