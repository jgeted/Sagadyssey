# Sagadyssey NPC 语言与社会生活验收报告

v0.1 · 2026-11-19 · Minecraft 1.21.11 · NeoForge 21.11.48

## 验收结论

**原实施计划未通过整体验收。** 全量自动构建和双客户端会话场景通过。A08 的保密要求存在实现缺口，B05 的强制重启回归出现失败，A21 的完整复员交接还缺战争模块的业务记录。验收范围以原计划的 A01–A24、B01–B12 为准。[原实施计划](Sagadyssey_NPC语言与社会生活实施计划_20261112_v0.1.md) · [待验收版本的实施说明](docs/归档/NPC社会生活/历版P4实施说明/Sagadyssey_NPC语言与社会生活_P4实施说明_20261116_v0.6.md)

| 影响项 | 发现与证据 |
| --- | --- |
| A08 私密信息 | 教区管理的成书仍把正文写入原版书籍的物品组件。原版右键与讲台的服务端阅读权限拦截已覆盖，组件仍随库存同步，服务端界面拦截覆盖不到这一步。[成书实现](increments/minecraft-1.21.11-migration-20261111/workspace/src/main/java/com/jgeted/sagadyssey/social/religion/life/ChurchLifeService.java#L390) |
| A09 文书理解 | 原资格检查、本人委托、现场听懂与代读收费已有游戏内证据。跨语言代读沿用已登记正文。原样导入的外语文本仍缺独立译文，完整理解路径未通过。 |
| B05 异常恢复 | 清洁构建的 233 项通过。打开强制跨进程恢复后，233 项中有 1 项失败，教区书记的抄本未在 1,802 刻内达到成书和用料断言。NPC 借粮的原债务和结清凭据在独立重启测试中通过。在全量回归副本中，原任务最终因超过截止刻而取消，劳动进度停在 96/240。使用同一停服快照单独重跑，以及重新保存再单独重跑，均达到原成书断言。全套组合失败保留，生产环境复工缺陷尚无独立复现。[scribe-isolated](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-acceptance-20261119-scribe-isolated.log) · [scribe-restart](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-acceptance-20261119-scribe-restart.log)。 [b05-restart](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-acceptance-20261119-b05-restart.log) · [food-restart-b](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-acceptance-20261119-food-restart-b.log) |
| A21 战后复员 | 有限冲突回家后的生活计划已验证。其他战争类型仍缺可接入的原征召、复员与职责交接事件，完整复员验收依赖这些记录。 |

## 本轮实测

| 场景 | 证据与结果 |
| --- | --- |
| 全新隔离世界 | 776 项单元测试通过，233 项游戏内测试通过，生产包校验通过。[fresh](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-acceptance-20261119-fresh.log) |
| 两个真实客户端同服 | 960 × 560 中文界面。A 向同一名农户询问工作，B 收到「对方正在与别人说话」。A 关闭会话后，B 收到自己的初见问候。随后测试 NPC 死亡，B 的对话窗口关闭。截图右上角为本机离线验收服的原版聊天签名提示。[A 的对话](increments/minecraft-1.21.11-migration-20261111/workspace/run/npc-acceptance-20261119-clients-c/evidence/screenshots/a-work.png) · [B 的忙碌提示](increments/minecraft-1.21.11-migration-20261111/workspace/run/npc-acceptance-20261119-clients-c/evidence/screenshots/b-busy.png) · [B 的独立会话](increments/minecraft-1.21.11-migration-20261111/workspace/run/npc-acceptance-20261119-clients-c/evidence/screenshots/b-own.png) · [client-server-c](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-acceptance-20261119-client-server-c.log) |
| 本地旧客户端存档 | 只读复制「新的世界」，存档版本 4671。副本跑过全部 233 项。源快照已有 1 个人物标识，且无已登记的教区文书和信用账本。旧信用另用包含实际旧债务的夹具副本验证，原债务可继续结算。[player-replay](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-acceptance-20261119-player-replay.log) · [old-credit](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-acceptance-20261119-old-credit.log) |
| 实物借还与重启 | 在原 NPC 自主借还场景中，4 份请求议到 2 份，实际交付后才登记债务。归还后原义务余额为 0。另一服务端进程恢复同一债务和付款回执，重放没有再次扣账。[food-save-b](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-acceptance-20261119-food-save-b.log) · [food-restart-b](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-acceptance-20261119-food-restart-b.log) |
| 128 人开关对照 | 两组各采样 2,000 刻，各完成 32 笔实际订单。社会活动关闭组 p95 为 22.37 毫秒，开启组为 16.69 毫秒。两组均无超过 50 毫秒的游戏刻。结果适用于本机两组场景。[profile-128-off](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-acceptance-20261119-profile-128-off.log) · [profile-128-on](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-acceptance-20261119-profile-128-on.log) |
| 16 人无人干预 | 连续 72,000 刻，4 笔实物订单各交付一次，最长规划等待 6 刻。全段无超过 50 毫秒的刻，末 4,096 刻 p95 为 4.10 毫秒。[soak-16](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-acceptance-20261119-soak-16.log) |

双客户端验收夹具使用项目的 NeoForge 运行配置，只在本机回环地址启动。客户端走原人物面板和对话按钮，测试代码放在隔离构建目录。原玩家世界作为只读复制来源，场景执行都落到隔离副本。

## A01–A24 逐项记录

| 编号 | 判定 | 验收依据 |
| --- | --- | --- |
| A01 | 部分验证 | 旧会话、来源追问、同进程再次见面有测试。原玩家人物跨真实客户端重连的持续会话仍需单独确认。 |
| A02 | 通过 | 两名同职业 NPC 根据各自原聚落回答。原家庭成员可得到该户身份信息。 |
| A03 | 通过 | 无来源的消息和远处资源状态不会作为本地已知事实提供。过时事实有单独表达。 |
| A04 | 通过 | 目击、转述、文书和内容修订有来源记录。 |
| A05 | 通过 | 同源循环不会被计入新的独立证据。 |
| A06 | 通过 | 更正保留被替换的旧说法，先到场核对者先取得新版事实。 |
| A07 | 通过 | 现场语言和距离对照有测试，远处居民没有取得公告内容。 |
| A08 | 未通过 | 受限书籍正文仍在库存物品数据中。普通对话的拒绝话术和话题列表已通过服务端测试。 |
| A09 | 部分验证 | 识字、原文访问、当面听懂以及本人委托的条件有覆盖。外语原文独立译文路径待接入。 |
| A10 | 通过 | 紧急赠粮和借粮均有真实交付，两者生成的债务状态有对照。 |
| A11 | 通过 | 同一转移回执只确认一次义务和关系记忆。 |
| A12 | 通过 | 已接受的借粮约定在库存变化后可失效。减量后的新提案需要明确接受。 |
| A13 | 通过 | 受托库存、权利冲突与存量预留均有自动回归。 |
| A14 | 部分验证 | 忙碌提示、生产阻塞解释和工作连续性有覆盖。完整劳动与对话调度的客户端观察待扩展。 |
| A15 | 通过 | 两名原居民在无需玩家参与的条件下完成借粮、归还和记忆记录。 |
| A16 | 通过 | 4 份请求改为 2 份，出借方保留实际口粮，库存不足则终止提案。 |
| A17 | 通过 | 原借粮义务凭实物转移确认还款，口头声明不扣减余额。 |
| A18 | 通过 | 机构和私产协作均核验实际权利或职位。已撤职人员的操作被拒。 |
| A19 | 通过 | 聚餐实际支出两份口粮，教区活动验证到场、同意和场地。 |
| A20 | 部分验证 | 原人物迁居、部分货物和义务通过卸载或重启复核。书记复工场景仍有失败。 |
| A21 | 依赖阻塞 | 有限冲突返乡有验证。其他战争类型须先产生可接入的复员和职责交接记录。 |
| A22 | 通过当前样本 | 16 人连续无人干预 72,000 刻，原 4 笔实际订单各完成一次。规划队列最长等待 6 刻。 |
| A23 | 通过 | 当前后期配置只对登记聚落启用相应公开雇佣规则，原聚落配置保存后仍可读。 |
| A24 | 部分验证 | 两个中文客户端的问答和按钮经过实际观察。完整台词和场景覆盖仍有缺项。 |

## B01–B12 逐项记录

| 编号 | 判定 | 验收依据 |
| --- | --- | --- |
| B01 | 通过 | 双客户端同一 NPC 的忙碌提示、接续和会话隔离通过。人物 ID 与窗口截图留存。 |
| B02 | 通过 | 过期或重复会话动作由服务端拒绝，重放结清凭据不改变原余额。 |
| B03 | 部分验证 | 真实客户端验证原 NPC 死亡后自动结束会话。替换实体和重连组合仍待复测。 |
| B04 | 通过 | 未交付取消、背包满、原件缺失与路径受阻的测试有对应退出或等待结果。 |
| B05 | 未通过 | 强制重启回归有一项失败。接受、取货、交付、偿还各边界的异常停机矩阵仍未覆盖完整。 |
| B06 | 通过 | 更换传话人后仍按原根消息识别同源证据。 |
| B07 | 通过 | 更正、置信度降低及旧消息重放的自动测试通过。 |
| B08 | 部分验证 | 正常休息和活动时间推进有回归。睡眠跳时、修改昼夜和未结义务的完整组合仍待实测。 |
| B09 | 通过当前样本 | 本地旧世界副本和旧个人信用账本夹具均回放成功。「新的世界」的样本只覆盖其原有数据。 |
| B10 | 部分验证 | 中文通用回退有覆盖。原样导入外语书时还缺译文缺失的回退流程。 |
| B11 | 通过当前样本 | 16 人连续无人干预 72,000 刻，原 4 笔实际订单各完成一次。规划队列最长等待 6 刻。 |
| B12 | 部分验证 | 社会活动开关对照覆盖实物订单和自动消息传播。关停期间保留未结义务、随后重新开启并继续履行的一次完整联动仍需实测。 |

## 复验入口

使用实施计划指定的 1.21.11 工作区。本轮新增的 Gradle 定向筛选与双客户端夹具位于隔离构建目录。全量构建运行 Gradle 的 `test verifySocialSystem verifyProductionJar runGameTestServer`，GameTest 指定独立的 `phase9GameTestRun`。强制重启使用 `phase4RequireRestart=true` 和停服快照标签 `gameTestRestartFrom`。借粮结清先用 `npcSocialCheckpoint=write`，新进程切到 `read`。本轮生产包 SHA-256 为 `d1b050212be5b2f1957cf6158974dea6202e6c4cd7d15817f9a84c88ac510e90`。[生产 JAR](increments/minecraft-1.21.11-migration-20261111/workspace/build/p4-social-20261113/libs/sagadyssey-1.9.0.jar)

本轮双客户端标识与交互记录可查原始文件。[参与者及 NPC 编号](increments/minecraft-1.21.11-migration-20261111/workspace/run/npc-acceptance-20261119-clients-c/evidence/server-ready.txt) · [A 的对话记录](increments/minecraft-1.21.11-migration-20261111/workspace/run/npc-acceptance-20261119-clients-c/evidence/a-open.txt) · [B 的关闭记录](increments/minecraft-1.21.11-migration-20261111/workspace/run/npc-acceptance-20261119-clients-c/evidence/b-death.txt)
