# 测试与验收

## 1.0.5 收藏、继续阅读与单题标记

2026-11-29 使用既有 ARM64/proot 构建入口执行协议回归：**88 项通过，0 失败、0 错误、0 跳过**。较 1.0.4 的 76 项新增 12 项，全部使用人工合成题卡与合成密钥。

| 新增范围 | 数量 | 实际断言 |
|---|---:|---|
| FileOfflineTemplateStoreTest 新增方法 | 9 | 学习记录只进加密索引并跨重启保留、题卡密文逐字节不变；同编号导入保留收藏、裁剪已删除叶题并清空失效进度，首次普通导入忽略外部状态；状态索引提交失败回滚且不重写正文；三线程并发收藏/标记互不覆盖；嵌套叶题标签、父题拒绝、页签/时间边界；删除题卡与清空库删除记录；旧索引缺 study 字段时默认空且不改写索引；replaceAll 在替换前拒绝非法引用；显式替换发布学习状态且旧格式数据不清空为默认 |
| OfflineBackupArchiveTest 新增方法 | 3 | v2 归档完整往返收藏/进度/多标记；独立实现的 v1 线格式（不含 study 键）可读为空状态，头/清单版本不一致拒绝；认证 v2 中缺失 study 键或引用不存在叶题被拒绝 |
| OfflineStudyScreenTest（instrumentation，仅编译） | 3 | “全部”滚到第 10 题后切“解析”保留题号并记录进度、切回“全部”仍定位该题；恢复“原题”第 20 题、取消收藏、经标记清单跳到题库第 4 题并新增标记；恢复“全部”第 24 题时不把第 1 题写回进度 |

复现：

```sh
python3 tools/build-android.py --release -- \
  :protocol:test :app:assembleDebug :app:assembleRelease \
  :app:assembleDebugAndroidTest :app:lintDebug :app:lintRelease \
  -Pandroid.r8.maxWorkers=1
python3 tools/verify-apks.py --output artifacts/evidence/1.0.5/apk-verification.json
```

构建证据、Lint 汇总、APK 摘要与静态核验结果以本节和 `artifacts/evidence/1.0.5/` 为准；未执行的项目不记为通过。

最终 Release、AndroidTest 及两种 Lint 的成功构建日志为 `artifacts/logs/20261129T095430.290900Z.log`，历时 7 分钟，114 项任务中 29 项执行、85 项沿用已有结果；Release R8 使用 `-Pandroid.r8.maxWorkers=1`。之后 `artifacts/logs/20261129T100258.809064Z.log` 又以退出码 0 确认 Debug APK 可用，协议测试与 Debug 构建均为 `UP-TO-DATE`。协议测试 88 项实际执行通过的记录在 `artifacts/logs/20261129T091405.517245Z.log` 的 `:protocol:test` 任务段和 JUnit XML；该次 Gradle 总任务随后在 R8 失败，故只作为测试辅助日志，不冒充完整成功构建。两次 R8 中断日志分别保留为 `20261129T085913.549657Z.log`、`20261129T091405.517245Z.log`。构建完成后没有修改 app/protocol/Gradle 构建输入。

Debug 与 Release Lint 均为 **0 错误、14 警告、3 提示**。警告包含三个 Navigation 旧版自定义检查注册器导致的规则跳过、依赖版本提示及冗余 v26 资源目录；保留此静态分析覆盖限制，不声称所有规则完整执行。

三个 APK 均通过静态签名、包名/版本、SDK、ZIP CRC/对齐核验；Release 不可调试，Release 与 Debug 签名独立，测试包使用 Debug 证书，64 位原生库满足 16 KiB 对齐。Release：**2,824,971 字节**，SHA-256 `bea64a4ec3a9bf57dfa32f1b1ad7c667ec986d852b3c0e4384136796dc324549`。Debug：22,159,085 字节，SHA-256 `fe048159cf4261fcbf9f5534b06a14cbc6146dae20c93a90e2876c02ac435c59`。AndroidTest：996,170 字节，SHA-256 `e61184136fc71d7c55d3800b6119eaf2937719c9951317db10ef71a8c7549e6b`。Release 证书 SHA-256 `9138c44081d7ebab74f4d16df26e92d1cde9ffadb6dcc28364210c9d8d1f0b88`。完整报告与公开证书见 `artifacts/evidence/1.0.5/`。

88 项 JVM 回归全部通过，0 失败、0 错误、0 跳过；instrumentation 的 3 个新增场景仅编译，没有安装或执行。本版已发布于 [GitHub 原生版 1.0.5](https://github.com/2034974607/ZhiNengTiKa/releases/tag/native-v1.0.5)。没有做新功能真机测试、SAF 成功读写、Keystore 跨设备恢复、旋转/进程终止测试，也未调用真实学生 API。


## 1.0.4 更新检查与备份回归（历史）

2026-11-29 使用工程已有的 ARM64/proot 构建入口重新运行协议测试：**76 项通过，0 失败、0 错误、0 跳过**。其中原有 60 项、本轮存储原子替换回归 1 项、新备份归档 4 项、备份恢复 5 项、原生更新检查 6 项。没有跳过网络测试；本机 MockWebServer 使用既有 `-Djdk.net.usePlainSocketImpl=true` 主机选项，未改变应用网络配置。

| 新增范围 | 数量 | 实际断言 |
|---|---:|---|
| OfflineBackupArchiveTest | 4 | 清单/题卡往返且密文无明文题干；错口令、篡改、截断和数量不符拒绝；无效或重复目录记录在读取余下记录前被拒绝 |
| OfflineBackupRestoreTest | 5 | 不同合成密钥重加密；跨 64 KiB 记录；自定义/缺失目录精确保留；坏终止块和提交前取消保留旧索引；受损旧索引可恢复；空备份替换为空；存储上限 8 MiB 题卡完整往返 |
| NativeReleaseCheckerTest | 6 | 数字版本比较、忽略 Qt/草稿/预发布、跨页原生标签、不建议降级、限流/无原生错误、固定仓库发布链接；取消真实在途 HTTP Call 后无后续请求 |
| FileOfflineTemplateStoreTest 新增方法 | 1 | 替换索引提交失败时保留原库并清理新暂存文件 |

JUnit XML 位于 `protocol/build/test-results/test/`，HTML 报告位于 `protocol/build/reports/tests/test/`。初次直接调用 Gradle 未带上述 proot socket 选项，MockWebServer 的队列关闭失败；此后按既有构建入口重跑成功。早先一轮构建日志停在 Release 阶段且没有退出记录，不能当成完整构建成功。

复现：

```sh
python3 tools/build-android.py --release -- \
  :protocol:test :app:assembleDebug :app:assembleRelease \
  :app:assembleDebugAndroidTest :app:lintDebug :app:lintRelease
python3 tools/verify-apks.py
```

完整签名构建成功，用时 **9 分 40 秒**，134 项任务中 72 项执行、13 项来自缓存、49 项 `UP-TO-DATE`，日志为 `artifacts/logs/20261129T070844.367352Z.log`。Debug、签名 Release 和 instrumentation 测试 APK 均已生成。Debug / Release Lint 均为 **0 错误、4 警告、3 提示**；三个 Navigation 旧自定义检查注册器无法运行，另有一个冗余资源目录警告，提示为既有整型状态装箱建议。原始报告与工具链警告保留，不能据此声称所有静态规则完整覆盖。

完成提示时序修正后，三个 APK 又按当前源码刷新成功，用时 **4 分 38 秒**，119 项任务中 15 项执行、104 项 `UP-TO-DATE`，日志为 `artifacts/logs/20261129T071848.250616Z.log`。本次仅刷新 Android 产物，协议源码未再变化，未重复执行 76 项测试。两份成功构建日志随本轮交付证据保留。

最终三个 APK 均通过签名、版本/包名、最低 API 26 / 目标 API 35、ZIP CRC、ZIP 对齐及 64 位原生库 16 KiB 对齐核验。Release 不可调试，证书与 Debug 独立，测试包沿用 Debug 证书。Release 为 **2,792,203 字节**，SHA-256 为 `fbfc0ee60d4e49f6f672219257e1f8c99308190278bb6762f4dde2cc3a96f6fe`；Debug 为 22,046,382 字节，测试 APK 为 984,078 字节。完整摘要、公开证书和原始核验输出见 `artifacts/evidence/apk-verification.json` 及交付归档的 `evidence/`，核验不安装或运行应用。

当前 instrumentation 源码共 4 个场景，本轮仅编译，没有安装或执行；历史两个真机测试不能记为本轮新功能通过。本轮没有执行实际 SAF 读写、Android Keystore 跨设备恢复、旋转/后台进程终止、最大容量堆内存与耗时，或安装后访问 GitHub。主机跨密钥测试不能等同于真机换机验收。真实学生 API 也未调用。操作步骤和事务边界见[更新与备份说明](docs/backup-and-updates.md)。

## 1.0.3 设置页更新的验证范围

APK 构建输入为 `786ffd1fc1fe411702b09c63f512c2e7fd12cd3e`。Debug、Release 与 AndroidTest APK 编译成功，Release Lint 为 **0 错误、14 警告、3 提示**；构建耗时 6 分 7 秒，124 项任务中 55 项执行、69 项沿用已有结果。三个 APK 均通过签名、包名/版本、ZIP 完整性与对齐检查，Release 的贡献人员文案、三张本地头像、GitHub 图标及仓库入口已做资源核验。

本轮未重跑 JVM 单元测试、未安装到手机、未执行 instrumentation 或设置页视觉验收。14 项 Lint 警告包含已有 Navigation 自定义检查兼容性限制，完整内容保留在发布报告中。1.0.1 的 60 项 JVM 回归与 1.0.0 的两项真机测试分别属于历史版本，不能算作 1.0.3 的新测试结果。

GitHub 发布直接复用已核验的三个 APK；发布源码的 `app/`、`protocol/`、Gradle 配置、wrapper 与构建脚本须与上述构建提交逐项相同。发布清单、静态检查原始报告与构建日志在 [native-v1.0.3 发布页](https://github.com/2034974607/ZhiNengTiKa/releases/tag/native-v1.0.3) 一同提供，来源说明见[发布说明](docs/github-release.md)。

## 1.0.1 离线整库修复回归（历史）

本轮新增的文件存储（17 项）、科目识别（6 项）与批量导入（5 项）测试，与原 32 项一起重新执行：**60 项通过，0 失败、0 错误、0 跳过**。本轮手机操作已停止，未执行新的手机安装、SAF 导入或 instrumentation；已编译的新 UI 测试不记为设备测试通过。另以真实提取 ZIP 调用产品 `OfflineLibraryImporter` 与 `FileOfflineTemplateStore`，在主机 JVM 使用 AES-GCM 实际落盘：旧 100 张迁移后补入 419 张并更新 100 张，最终 519 张；目录 519 条，六科数量为 67/101/87/111/84/69，重启后全部 7,355 道题可读。再次导入为 0 新增 / 519 更新，没有重复题卡，旧 ID 保留。目录列表只解密一个元数据索引，打开单卡只解密索引和该卡。

验收报告为 `protocol/build/reports/offline-library-verification.json`，复现命令见[离线资料库](docs/offline-library.md)。以上是主机导入/存储验证；本轮 Android UI、SAF 和 Keystore 的实际执行范围以修复版交付报告为准，下方真机记录属于 1.0.0，不能直接算作 1.0.1 的验收。

## 1.0.0 已执行的本地测试（历史）

`protocol` 模块使用 JDK 17、JUnit 4 和本机 MockWebServer，全部夹具为人工构造的合成数据。最近一次协议测试实际执行 **32 个，32 通过，0 失败，0 错误，0 跳过**。报告路径：`protocol/build/test-results/test/`、`protocol/build/reports/tests/test/`，交付证据内保留 JUnit XML 和日志。2026-11-28 的末次构建仅升级 Android UI 测试依赖并补充验收工具/文档，协议源码未变；`:protocol:test` 为 Gradle `UP-TO-DATE`，不能写作本轮重新执行 32 项。

| 范围 | 数量 | 关键断言 |
|---|---:|---|
| ProtocolCryptoTest | 2 | 固定合成摘要向量；UTF-8、空串、块边界 AES 往返 |
| TemplateParserTest | 2 | 题目/子题解密与顺序；无效业务响应和密文拒绝 |
| TemplateParserBoundariesTest | 4 | 全题组保序、重复 ID、树/JSON 深度、2,000 题边界 |
| AnswerLettersTest | 1 | 只读取可见选项文本，忽略 HTML 标签字母 |
| StudentApiTest | 7 | 同一时间戳、请求头/schema、业务码/gzip、503 不重放、307 不外传凭据、上传 URL 编码、缺学生身份拒绝 |
| ApiRobustnessTest | 6 | 终止回调恰好一次、取消后真实 Call 完成、同步构造与 Call 创建失败释放保护、JSON 深度与 gzip 解压后 8 MiB 上限 |
| TemplateTransferTest | 10 | 旧/新格式、隐私字段白名单、非法导入、UTF-8/编号限制、递归预算、两行目录、HTML 净化与全层级导出 |

```sh
python3 tools/build-android.py -- :protocol:test
```

这些测试没有连接 `www.xinjiaoyu.com` 或第三方二维码服务，也没有使用任何真实账号、题卡或作业。AES 往返不等于对服务端密文的跨实现验证。

## Android 构建与静态产物检查（1.0.0 历史）

本节以及后续 instrumentation、安装、验收脚本、真机清单和性能各节均描述 1.0.0 历史；其中“本轮”“本次”“最终”均仅指该版本的验收，不能作为 1.0.3 或 1.0.4 结果。

已实际生成最终 Debug、独立签名且经过 R8/资源收缩的 Release，以及 Debug instrumentation 测试 APK。三个 APK 的完整静态核验均通过；Release 与 Debug 证书独立，测试 APK 与 Debug 证书相同，均为最低 API 26 / 目标 API 35。构建脚本、固定版本和复现步骤见 [BUILDING.md](BUILDING.md)。最终交付目录的构建日志及 APK 核验 JSON 是对应交付物的证据；较早日志中的失败、中断或主动取消保留用来解释修正，不代表最终结果。

`tools/verify-apks.py` 执行：

- 官方 `apksigner.jar` 验签，记录证书公开指纹与适用 API 范围。
- aapt2 检查包名、版本、min/target SDK、权限和 `debuggable`；Release 与 Debug 包名和证书不同。
- ZIP CRC 和 SHA-256；`zipalign -c -P 16 4`。
- APK 原生 `.so` 的 ELF LOAD 对齐：ARM64 / x86_64 至少 16 KiB。ZXing 本身为 Java，CameraX/Compose 仍有三组 native 库；没有本工程自己的 C++ 或 Qt 运行库。

验签或文件对齐通过不能证明 Release R8 后所有运行时路径都正确。没有实际执行的路径明确列在下方。

首轮完整 Lint 找到一个真实 API 兼容错误：API 27 的 `windowLightNavigationBar` 放在了 API 26 基础主题中。已改成 `values-v27` 资源；同时增加 Android 12+ `dataExtractionRules`，明确排除云备份和设备迁移。未关闭 NewApi 检查、未生成忽略错误的 baseline。

Navigation 2.8.9 自带的部分自定义 Lint 检查与当前 Lint API 不兼容，会报告 `ObsoleteLintCustomCheck` 并跳过对应 Navigation 检查。这是静态分析覆盖的已知限制，不影响 APK 构建；最终报告保留原始警告，不写作“全部规则覆盖”。

最终 Debug 与 Release 均为 **0 错误、4 警告、3 提示**：三个 Navigation 自定义注册器过旧警告，一个最低版本已为 26 时 `mipmap-anydpi-v26` 多余的资源目录警告；提示为三个整型状态装箱建议。早前 API/备份声明修正、11 分 1 秒签名构建及 2 分 21 秒静态报告刷新保留为历史记录。2026-11-28 升级测试依赖后的完整签名构建成功，用时 **4 分 27 秒**，135 项任务中 29 项执行、106 项 `UP-TO-DATE`，日志为交付报告 `build-logs/20261128T043932.019568Z.log`。Debug 摘要不变，Release 因版本控制元数据变化而摘要改变，测试 APK 因依赖更新而变化；三个最终 APK 已重新静态核验，不声称逐字节可重复构建。

## Instrumentation 测试（真机已执行）

2026-11-28 在 OPPO PHY120、Android 17 / API 37、arm64-v8a、Android user0 上实际执行 `AppNavigationTest`。手机另有 user999（MultiApp），三个应用包均不在该用户安装；本轮使用用户重新明确授权的手机工具与 Shizuku shell（uid0），每次应用操作明确限定 user0。

| 确切测试方法 | 断言范围 | 最终结果 |
|---|---|---|
| `homeShowsQueryAndAccountNavigationOpensLoginForm` | 空编号查询禁用；账号导航显示登录表单和密码标签 | 通过 |
| `offlineSyntheticCardNeverOffersSubmission` | 载入内置合成题卡、打开只读详情、没有“作业”入口、有“全部”页 | 通过 |

最终测试 APK 使用 Espresso 3.7.0、runner 1.7.0、JUnit 扩展 1.3.0。两个方法各有状态码 `1` 开始与 `0` 成功，最终 `OK (2 tests)`、`INSTRUMENTATION_CODE: -1`，**2 开始、2 通过、0 失败、0 跳过**，JUnit 报告耗时 6.206 秒。完整输出与摘要存于交付报告的 `evidence/device-20261128/instrumentation-final-stdout.txt` 和 `session-final.json`；APK 摘要见[真机记录](docs/device-results-20261128.md)。这仅覆盖 Debug 的两个场景，不能记为 Release instrumentation 或全部验收通过。

此前 Espresso 3.5.0 的两个测试实际开始并均失败，原因是测试基础设施初始化时反射不存在的 `InputManager.getInstance()`；**旧结果为 0 通过、2 失败**，失败摘录保留且明确不是完整原始 stdout。官方[修复提交](https://github.com/android/android-test/commit/fddcda4adc8eaba515fbf2d790cf8dfe5c1b722d)在现代 Android 上改用 `Context.getSystemService(InputManager.class)`。本轮只升级测试依赖和相应锁/许可清单，业务实现、Compose 版本与 Release 运行依赖未变，没有降低断言或跳过测试。

测试前单独观察 Debug 稳定显示未登录、无已保存账号、无最近访问、离线库/目录均为空且没有存储错误。应用启动会读取自己的加密账号存储；测试没有输入凭据或点击登录。第二项测试会在 Debug 私有离线库创建或刷新内置合成示例，**测试存在本地写入**，结束后示例保留。Release 与 Debug 私有存储分开；离线详情不接收账号、不读写在线草稿/提交标记。没有触发线上业务操作，也没有抓包，不能据此宣称验证了零网络。

## 安装、设备通道与异常记录

Release/Debug 起初已经安装，先核对其摘要精确匹配旧交付，未重新安装 Debug；新装测试包后，因测试依赖修复而在保留数据的前提下更新 Release 与测试包，并再次核对最终安装摘要。全程没有卸载或清数据。旧版[验收脚本](tools/acceptance-device.py)要求干净单用户设备，本设备既有 user999 又有现存包，**该脚本和旧 48 条命令计划从未执行**。本次是独立、明确限定 user0 的受限验收，不证明 user999 或跨用户隔离。

初次安装命令因 `pm` 对 `-` 的解析返回 255；只读确认包仍不存在后修正为 `-- -` 才完成安装。初次 `am` 启动因 shell 缺少 `BOOTCLASSPATH` / `DEX2OATBOOTCLASSPATH` 在 Java VM 创建前中止（134），未观察到测试开始；确认没有活动 instrumentation 后，仅为当前命令从 zygote 导入两个标准变量，没有更改系统配置。另一批性能命令因 Binder 输出直接定向共享存储而失败，包装未在首错停止；这批有效样本为 0，未计入结果。只读诊断后以管道捕获并校验状态/PID，得到后续有效记录。各类失败与最终成功分别保留，不以 shell 退出码单独判断业务成功。

早前 `shizukuStopped`、无障碍不可用和取消调用保留为历史；本次是在新的明确授权下恢复通道后执行，并非自动重放取消操作。[设备验收方案](docs/device-acceptance.md)说明后续授权与状态核实要求。

## 验收脚本的主机合成检查

```sh
python3 tools/check-device-acceptance.py
```

[合成检查脚本](tools/check-device-acceptance.py)本轮 **41 项通过、0 个 ADB 进程**，使用人工输出及模拟进程验证测试身份、异常停止、用户/包守卫，以及返回前台仅有 `WaitTime` 时保留缺失 `TotalTime`。时间汇总分别记录两种字段，空值不填成 0。这组检查不是上述 32 个 JVM 测试或两个真机测试，也不是性能测量；结果保存在交付报告 `evidence/device-runner-selfcheck.json`。默认计划仍不执行设备命令。

## 真机验收清单

| 场景 | 本次实际覆盖 | 剩余范围 |
|---|---|---|
| Release 安装/启动/返回 | 现有包摘要核验、保留数据更新、首页未登录/空查询禁用、进程冷启动及任务返回 | 从未安装状态首次安装/首次启动、其他 Android/API/ABI |
| 无账号离线合成示例 | Release 题干/选项/父子层级截图、只读无作业；先前版本的答案/解析/原题及切题操作；更新和冷启动后仍有一张示例 | 真实/复杂题卡排版、长列表和异常容量 |
| 系统文件选择器 | 最终 Release 导入选择器打开后取消并回库；导出选择器打开后取消，显示取消消息并返回详情 | 实际文件读写、JSON/目录导入、成功导出、过大/非法文件及提供方异常 |
| 浅深色/字体/横竖屏 | 当前系统字体缩放 1.0 的基础页面 | 主题切换、大字体、旋转均待执行 |
| 扫码/权限/相册 | 未执行 | 拒绝/再次授权、切镜头、合成 QR、相册恢复 |
| 多账号/缓存/登出 | 未使用真实账号 | 数据隔离、过期请求、跨用户行为 |
| 草稿/后台/URI | 内置离线示例保留至更新和冷启动后 | 在线作答快速返回、进程重建、URI 权限恢复 |
| 提交确认/断网/UNKNOWN | 仅既有本地协议分支测试 | 设备持久保护与获授权测试作业 |
| 清理/逐条删除 | 未执行 | 清理范围与确认行为 |

真实学生登录、取题、图片上传和不可逆答卷提交均未执行，需要单独获授权的测试账号、题卡和作业。没有同条件 Qt 对比，不声称全产品已通过验收。

## 性能

除既有主机 JVM 合成测量外，本轮对最终 Release 实际采集五次进程冷启动、五次同 PID 返回前台、一次 PSS 和初始页面帧记录。原始值、缺失字段与测量局限见[性能报告](PERFORMANCE.md)及[真机记录](docs/device-results-20261128.md)；未测量滚动性能、功耗、温升、峰值内存或真实上传耗时。
