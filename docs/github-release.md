# GitHub 原生版本发布说明

## 原生 Android 1.0.5

原生版 1.0.5 已发布到 [GitHub Release](https://github.com/2034974607/ZhiNengTiKa/releases/tag/native-v1.0.5)，源码标签 `native-v1.0.5` 对应提交 `e29114ce9cdb5ce4c05924c8f16d6af522118b4a`。发布附件包括 Release APK、Debug 与 AndroidTest APK、完整源码和构建/测试/核验证据归档，以及针对可下载附件生成的 `SHA256SUMS.txt`。

- Release APK：2,824,971 字节；SHA-256 `bea64a4ec3a9bf57dfa32f1b1ad7c667ec986d852b3c0e4384136796dc324549`。
- 88 项 JVM 测试通过，0 失败、0 错误、0 跳过；Debug / Release Lint 均 0 错误、14 警告、3 提示。
- 新增 3 个 AndroidTest 场景仅编译，没有安装或真机执行；没有调用真实学生 API。
- 原生 `native-v1.0.5` 使用独立版本标签，不改变 Qt 版 `v1.8.1` 的通用 Latest 入口。

收藏、继续阅读、单题标记和 v1/v2 加密备份迁移说明见[1.0.5 发布说明](release-1.0.5.md)。签名私钥、账号信息和真实题库未进入附件。

## 原生 Android 1.0.4（历史）

1.0.4 将原生稳定版更新检查、离线资料库加密备份与恢复发布到现有的 [2034974607/ZhiNengTiKa](https://github.com/2034974607/ZhiNengTiKa) 仓库。默认分支继续使用 `master`，衔接远端 1.0.3 发布历史，保留 Qt 与原生工程提交、标签及历史发布。

## 版本与安装

[native-v1.0.4](https://github.com/2034974607/ZhiNengTiKa/releases/tag/native-v1.0.4) 的 Android 版本为 `1.0.4` / `10004`。Release 包名 `app.zhinengtika.nativeapp`，最低 Android 8.0（API 26），沿用原生 1.0.0–1.0.3 的签名，可保留数据覆盖升级；**不要先卸载**。Release 证书 SHA-256 为 `9138c44081d7ebab74f4d16df26e92d1cde9ffadb6dcc28364210c9d8d1f0b88`。

[下载 Release APK](https://github.com/2034974607/ZhiNengTiKa/releases/download/native-v1.0.4/ZhiNengTiKa-native-1.0.4-release.apk)。Debug 与 AndroidTest APK 供开发使用，测试 APK 需配合 Debug 包；完整源码、验证报告、来源清单及 `SHA256SUMS.txt` 同页提供。

原生版与 Qt 版使用独立的包名、签名和版本序列。Qt 用户需单独安装原生版，旧私有数据不会自动迁移。旧 [Qt v1.8.1](https://github.com/2034974607/ZhiNengTiKa/releases/tag/v1.8.1) 及通用 `releases/latest` 入口保留；1.0.4 的原生更新检查分页读取 Releases，只比较 `native-vN.N.N` 稳定标签。

## 更新内容

- 设置中手动检查原生稳定更新，按数字比较版本，忽略 Qt、草稿与预发布；发现新版可打开对应发布页，网络或限流失败时保留手动入口。
- 使用 12–128 字符独立口令创建 `.ntkb` 加密备份，包含全部离线题卡、目录和主题，支持重新安装或换机后恢复。
- 恢复完整验证归档后，使用目标设备密钥重新加密，并一次发布新的离线库索引；**恢复会整体替换离线库，不进行合并**。提交前失败保留原库，主题在库提交后单独保存。
- 备份不包含账号、在线缓存/历史/草稿/提交标记、照片或设备密钥；系统自动备份仍关闭。口令不保存且无法找回。

完整操作、格式、容量与事务边界见[更新与备份说明](backup-and-updates.md)。

## APK 与对应源码

本轮先完成构建和核验，再提交源码。初次交付源码基于 `786ffd1fc1fe411702b09c63f512c2e7fd12cd3e` 的工作树，包含当时尚未提交的新增文件；全部 116 份源码与交付归档中的逐文件 SHA-256 核对相同后，完整提交为 `6840790`。该提交准确保留已构建的应用、协议、配置与测试输入。

最终发布源码还合并了远端 `f24f5eb5b502e24ba256d8d84cbcc657605d59aa` 的既有发布历史，并更新公开文档。发布清单再次比较 `app/`、`protocol/`、`gradle/`、根 Gradle 配置、wrapper 及 `tools/build-android.py`，要求与已核验构建快照逐项一致。三个 APK 原样复用，不因文档与历史交付脚本中的地址修改而重建，也不声称位级可重复构建。

最终提交、源码树及各附件摘要记录于 `github-release-manifest.json`；源码 ZIP 直接从最终提交生成。验证报告 ZIP 另附原始构建、JUnit、Lint、APK 静态核验、公开证书、R8 mapping，以及首次构建输入的逐文件摘要；首次交付中未提交或未发布的标记仅描述当时状态。

Release APK：2,792,203 字节。SHA-256：

```text
fbfc0ee60d4e49f6f672219257e1f8c99308190278bb6762f4dde2cc3a96f6fe
```

签名私钥、密码、账号数据、SDK、依赖缓存与真实题库不进入公开附件。源码以 AGPLv3 分发，第三方依赖和素材保留原许可。

## 验证范围

- **76 项 JVM 测试通过，0 失败、0 错误、0 跳过**：包括原子替换、错误口令/篡改/截断拒绝、跨合成密钥恢复、8 MiB 单卡边界、更新过滤与实际 HTTP 取消等。
- Debug、签名 Release、AndroidTest 构建通过；三个 APK 的签名、版本/包名、ZIP CRC/对齐、最低 API 26 / 目标 API 35 和 64 位原生库 16 KiB 对齐核验通过。
- Debug / Release Lint 均为 **0 错误、4 警告、3 提示**；保留已有 Navigation 自定义检查兼容性限制。
- 本轮 AndroidTest 仅编译，未安装或执行；实际 SAF 读写、Android Keystore 跨设备恢复、旋转/后台进程终止、最大容量性能和安装后的 GitHub 请求仍待设备验收。真实学生 API 未调用。

1.0.3 设置页、1.0.1 离线库与 1.0.0 真机验证分别保留历史范围，不能作为本轮新功能设备验收。详细证据见[测试报告](../TESTING.md)和[已知问题](known-issues.md)。
