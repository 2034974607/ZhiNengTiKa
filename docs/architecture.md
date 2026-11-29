# 结构与数据流

本工程包含 Android 应用和纯 JVM 协议模块。完整构建方法见 [BUILDING.md](../BUILDING.md)，业务差异见[功能对照](feature-comparison.md)，实际执行范围见 [TESTING.md](../TESTING.md)。

```mermaid
flowchart TD
    Home[Compose 首页 / 账号 / 设置] --> Detail[在线题卡详情与作业]
    Home --> Offline[离线资料库与只读详情]
    Home --> QR[CameraX + ZXing 本地扫码]
    QR --> Home
    Detail --> API[protocol: StudentApi]
    API --> Service[HTTPS 学生业务接口]
    API --> Parse[受限 JSON / 题树解析]
    Offline --> Transfer[protocol: TemplateTransfer]
    Transfer --> SAF[Android 系统文件选择器]
    Detail --> Draft[账号作用域草稿]
    Detail --> Journal[提交状态保护]
    Home --> Vault[账号会话 / 缓存 / 历史]
    Draft --> Cipher[Android Keystore + AES-GCM]
    Journal --> Cipher
    Vault --> Cipher
    Offline --> Cipher
    Home --> Updates[原生稳定版更新检查]
    Updates --> GitHub[GitHub Releases API]
    Home --> Backup[ViewModel / SAF 备份恢复]
    Backup --> Archive[protocol: 口令派生 AES-GCM 归档]
    Archive --> OfflineStore[逐卡暂存 / 原子发布索引]
    OfflineStore --> Cipher
```

## 模块职责

- [app](../app/build.gradle.kts) 管理 Compose 导航、Material 3 主题、Android 生命周期、系统权限、相机和文件选择器。数据仓库只保存本版沙箱内的数据。
- [protocol](../protocol/build.gradle.kts) 定义模型、固定协议、请求摘要、密文处理、响应与导入预算、答案字母提取和 HTML 导出。它不依赖 Android，可用本机合成夹具测试。
- [构建脚本](../tools/build-android.py) 设置实际主机工具与外部签名环境；[产物核验](../tools/verify-apks.py) 检查三个 APK；[交付脚本](../tools/package-delivery.py) 只打包已提交源码与核验后未改变的产物。

## 两种题卡来源

在线题卡与账号绑定，网络失败时可读取该账号的加密缓存。账号切换会取消过期加载，界面用账号作用域检查结果后才更新。

离线导入和合成示例独立于账号。导入按白名单重建模型，移除旧作答与账号元数据；只读界面没有作业入口，也不加载远端题图。1.0.1 的 `OfflineLibraryImporter` 统一多文件和 ZIP 导入，逐文件解析并汇总一个批次结果；优先选规范化题卡，跳过提取包中的原始重复副本、HTML 和元数据。`FileOfflineTemplateStore` 为每卡保存独立密文，以加密索引保存标题、学科、正文引用和摘要；列表用 `summaries()`，详情用 `card(id)`。更新按编号去重并保留旧 ID；新文件同步后才原子发布索引，旧库完整迁移成功后才清理旧 SharedPreferences 两键。离线文件可以导出为净化后的 HTML，不能通过导入内容伪造在线提交上下文。

## 离线学习记录（1.0.5）

`OfflineStudyState` 按卡保存收藏、阅读题号/页签和叶题 ID 到标记集合的映射。`StoredOfflineCard.study` 位于加密索引中，`card(id)` 和备份流将其叠加到正文模型；正文写盘时移除默认学习字段。学习记录更新只原子发布索引，不重写题卡密文；按字段在库锁内更新，避免进度和星标互相覆盖。普通同编号导入保留并裁剪现有状态，备份替换则显式接收归档状态，卡片与状态一次提交。

`OfflineStudyViewModel` 在 Activity 保留的作用域中串行处理加载、收藏、标记和阅读位置；页面代次阻止旧异步结果影响重新打开的题卡。界面先恢复位置，再开放位置观察与导航；全部/逐题切换同步题号，程序定位等待目标实际可见后才恢复记录。返回及备份/恢复前通过队列屏障等待已接收写入。修订号使资料库和首页在异步保存完成后刷新摘要。后台停止会投递位置，进程突停前未落盘的最后状态仍不能保证保存。

备份创建格式 v2，包含学习记录并验证题卡引用与题号；读取同时支持格式 v1，v1 恢复使用空学习状态。格式头与清单版本一致，认证块和 EOF 校验不变，1.0.4 不能读取 v2。详见[离线资料库](offline-library.md)及[备份说明](backup-and-updates.md)。

## 更新与便携备份

`NativeReleaseChecker` 不依赖学生 API 客户端；使用独立无凭证 OkHttp 客户端分页读取 GitHub Releases，只选择 `native-vN.N.N` 稳定发布。可取消协程绑定真实 HTTP Call，取消后停止读取与后续页；响应大小、JSON 深度、页数和请求耗时受限。发布页链接由固定仓库与已校验标签构造，不信任响应中的任意下载链接。下载、安装由浏览器和 Android 处理。

`BackupViewModel` 使用 Application context 与保留的协程作用域管理备份任务，跨 Activity 配置重建继续执行；口令只留内存，用完清除 CharArray，不写 Bundle。`OfflineDataBackup` 在 SAF 上操作文件。创建时通过 `withBackupSnapshot` 持有库锁、只解密一次索引并逐卡读取；`OfflineBackupArchive` 将目录和题卡作为独立帧流式写入口令派生的 AES-256-GCM 记录，不导出 Keystore 密钥或账号数据。

恢复先完整检查档案，再重新打开并校验；每条目录先验字段和唯一性，每卡检查 JSON/题树预算，归档必须验证认证终止块与原始 EOF。`replaceAll` 独立于受损旧索引暂存新卡，使用新设备密钥加密，在取消检查后只提交一次替换索引；失败清理暂存文件，原库在提交前保持可读。目录按备份精确保留，不从题卡重新生成。索引提交后尽力清理旧文件，再单独更新主题；没有全应用事务或突然断电目录持久性的承诺。范围与容量见[更新与备份说明](backup-and-updates.md)。

## 草稿与不可逆请求

草稿读取成功后才启用自动保存，避免读取失败时覆盖旧内容。编辑有防抖写入，受控返回与后台事件尝试刷新当前快照；同一把协程互斥锁序列化写入和提交后的清除。选择的照片只有在取得持久读取权限后才加入草稿；授权处理期间禁用提交与受控返回，防止确认快照遗漏仍在准备的图片。

最终确认取得不可变作答快照。照片预处理和上传完成后，应用先持久写入本机未知状态，再发送答卷。答卷请求为一次性 body，禁用自动重试与重定向。协程取消只请求取消网络；实际 OkHttp 终止回调才释放进程内执行保护。本机未知标记保留到服务端明确成功，或用户人工核实后确认解锁。上传和答卷是两个请求，不构成事务；上传成功不代表作业提交成功。

## 预算与边界

协议和导入均限制解压后字节数、JSON 深度、题树深度与题目数量。离线库还有总容量和条目数限制。题目富文本由原生 TextView 处理有限 HTML，无法提供浏览器级 CSS、MathML 或 JavaScript 公式排版。

这些机制已存在于源码，但 Android Keystore、URI 授权、后台刷新与相机行为仍需在实际设备验证。主机 JVM 测试和 APK 验签的适用范围见[测试报告](../TESTING.md)，不得据此推断全部运行时路径已通过。
