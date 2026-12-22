# 离线词典验收记录

## 当前版本 0.9.12-debug

- 固定 ECDICT 快照为 `9c46923fb81a2eb6c264a3a1689562ea7bc56b6a`，共 770,611 条。完整词库 ZIP 校验通过，SHA-256 为 `A81BCBA5D09F97C4915E9088B98C8D23BF9B7330E6D78EE2EE0AA40FB73D6E9B`。
- 内置常用词库已切换到带词频、学习标签和词典等级元数据的 v2 数据库。应用保留 25,000 条常用词目，完整 770,611 条数据可选装，避免所有人安装时都下载完整数据。
- Python 词库测试 6 项通过。Android Gradle 单元测试 2,703 项通过，0 失败，0 错误。`assembleDebug` 构建成功。
- 已将调试 APK 覆盖安装到 Pixel Tablet API 35 模拟器，`study.english` 主界面成功启动，进程保持运行。APK 调试签名校验通过。
- 完整 ECDICT 包已通过 ZIP 完整性检查，组合测试包包含 APK、数据包、应用许可证和 ECDICT 的 MIT 许可证。
- 本轮没有在模拟器中完成 770,611 条词库的整库导入。因此首次导入耗时、设备空间、应用重启后完整检索和实体平板兼容性仍待验收。

## 0.9.11 历史验收记录

日期：2026-12-14。环境：Pixel Tablet API 35 模拟器，Android 15，调试版 `study.english`。

## 首次安装及断网查词

1. 建立独立的模拟器用户 `DictionaryCheck`，安装调试版。用户 11 原先没有此应用，未导入 CSV 词库。
2. 关闭 Wi-Fi 和移动数据，打开资料库的「Ask AI」和「Offline dictionary」。
3. 查询 `resilience`。词卡显示英式音标、中英词义、英语释义折叠入口，以及 AI 讲解按钮。模拟器系统设置确认 Wi-Fi 和移动数据均关闭。
4. 在同一首次安装用户查询 `swum`。结果显示词条 `swim` 和「Match for swum」，同时显示 swim 的释义。
5. 打开「Manage dictionaries」。显示内置 ECDICT 离线词典的 25,000 条记录。此用户的用户词典包表为空，说明本次查词来自应用自带词库。

## 覆盖安装与旧用户数据

在 owner 用户的安装上覆盖安装新调试 APK 前后，分别导出 `english_dictionary.db`。文件大小均为 103,145,472 字节，SHA-256 均为 `129e59a4f296ac024985bf0c01ebdc3198b92065e75dd805081c4dcce4bb13e7`。导出的数据库词库包为旧版停用词库 770,611 条和启用词库 `study-pack-alpha.csv` 2 条，前后记录一致。原有资料库仍包含 EBSCO PDF、EPUB、TXT 及学习笔记。

## 自动检查

- Android Gradle 单元测试：2,700 个测试用例，0 失败，0 错误。
- 词典 Kotlin 单元测试：10 个测试，包括 CSV 格式、重名词条优先、词形正反索引和无效输入。
- Python 离线检查：4 项通过，检查 25,000 条数据库完整性、UTF-8 中文释义、词形索引目标、SQLite 查询计划及数据库构建结果可重复性。
- ECDICT 数据库：SQLite `integrity_check` 返回 `ok`，`user_version` 为 1。

## 截图与限制

- 首次安装、断网查询：`.toolchain/acceptance/dictionary-fresh-offline.png`
- 首次安装、词形回查：`.toolchain/acceptance/dictionary-fresh-inflection.xml`
- 首次安装、内置词典管理页：`.toolchain/acceptance/dictionary-fresh.xml`
- 覆盖安装后主资料库：`.toolchain/acceptance/dictionary-main-user.xml`

这些测试使用模拟器且没有触笔。真机首次安装耗时、词典 5.7 MB SQLite 首次复制性能和触控行为还需要在实体平板上检查。内置查询和朗读不需要网络。点击「Ask AI about this term」仍需要配置好的模型服务及网络。
