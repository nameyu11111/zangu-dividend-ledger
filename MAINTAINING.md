# 维护流程 / Maintaining

## 每次优化前：先看 Fork 和 PR

在改代码前先执行：

```powershell
./scripts/check-forks.ps1
```

或手动检查：

```bash
gh api repos/nameyu11111/zangu-dividend-ledger/forks --paginate \
  --jq '.[] | [.full_name, .pushed_at, .html_url] | @tsv'

gh pr list --repo nameyu11111/zangu-dividend-ledger \
  --state open --limit 50
```

对每个有近期提交的 Fork：

1. 看它相对 `main` 的提交和 diff，不只看 README。
2. 判断是否值得吸收：是否符合“本地优先、单人账本、A 股收息”的定位。
3. 安全检查：不引入密钥、真实账本、来源不明依赖、越权/上传/执行外部代码。
4. 值得吸收时，优先做等价实现，而不是直接覆盖主线；保留原作者思路和来源链接。
5. 更新 `CONTRIBUTORS.md`，在提交信息里加 `Contributed-by: @handle` 或 `Co-authored-by:`，Release 说明里写明来源。
6. 不值得吸收时，在 PR/Issue 说明原因；不直接关闭，除非违规。

## 贡献者署名

- 代码、文档、设计思路、测试用例、数据口径修正都算贡献。
- 只接受可公开引用的 GitHub 身份；不记录真实姓名、邮箱、设备信息。
- 具体格式见 [CONTRIBUTORS.md](CONTRIBUTORS.md)。

## 主线规则

- `main` 受保护：PR + CI `build` 必过，禁强推/删除。
- 贡献者通过 Fork/PR 提交；没有精力审核时 PR 可以保持未合并，贡献者可在自己的 Fork 继续维护。
- 官方 Release 只从受保护主线或 CI 构建；下载者自行校验 SHA-256 与签名。
