# Sagadyssey NPC 语言与社会生活复验报告

2026-11-19 · v0.2 · Minecraft 1.21.11 · Sagadyssey 1.9.0 · 联机协议 28

## 验收结论

**本轮修复复验通过，原实施计划的整体验收仍未通过。** 文书库存保密、外语译文及重启续办、书记复工均通过。B05 的同意借粮、取货、交付、偿还四个已保存节点均通过强制退出后的复验。A21 完整战后复员仍依赖战争模块的征召、正式复员和职责交接记录。[原实施计划](Sagadyssey_NPC语言与社会生活实施计划_20261112_v0.1.md) · [本轮被验版本 v0.7](Sagadyssey_NPC语言与社会生活_P4实施说明_20261119_v0.7.md) · [首次验收全项记录](Sagadyssey_NPC语言与社会生活_验收报告_20261119_v0.1.md)

## 构建和自动测试

| 项目 | 实测结果 |
| --- | --- |
| 单元测试与生产包 | 776 项单元测试通过，0 失败、0 错误、0 跳过。社会系统检查与生产 JAR 校验通过。[本轮构建日志](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-reaccept-20261119-full.log) · [单元测试报告](increments/minecraft-1.21.11-migration-20261111/workspace/build/p4-social-20261113/reports/tests/test/index.html) |
| 全量常规 GameTest | 新的隔离测试世界中 233 项必测全部通过，并写出后续复验所需检查点。[常规结果](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-reaccept-20261119-full.log) |
| 强制跨进程恢复 | 从本轮检查点打开强制恢复断言，234 项必测全部通过。原书记完成同一抄写任务，只消耗一套材料。借粮的原结清回执可重放，余额保持不变。此为复验模式独立计数。[强制恢复结果](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-reaccept-20261119-forced.log) |
| 外语译文存档续办 | 从含独立译文和未完成报价的快照加载，在新进程完成原报价，只结算一次。原样外语文书缺译文时拒绝办理，不先扣款。[译文重启结果](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-reaccept-20261119-translation-resume.log) · [缺译文的常规回归](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-reaccept-20261119-full.log) |
| 旧存档与个人信用 | 旧教区样本保留原 1,030 名人物、686 条生活记录、102 份文书正文及实物指纹。既有玩家世界「新的世界」副本保留源档中的 1 名人物，该源档的教区文书和 NPC 生活记录为空。原绿宝石欠款在读取旧信用档后仍能偿还。[旧教区存档](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-reaccept-20261119-old-archive.log) · [玩家世界副本](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-reaccept-20261119-player-replay.log) · [旧信用回归](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-reaccept-20261119-old-credit.log) |

## 两个真实客户端

| 场景 | 实测结果 |
| --- | --- |
| A08 · 库存与文书保密 | 两名玩家的客户端库存均收到通用「登记文书」封面。授权玩家持书和在真实讲台上都能阅读正文，并能从讲台取回原书。未授权玩家在两处均被拒绝，客户端没有打开正文。一般对话的私密回答、拒绝话术和话题列表另有服务端自动回归。[手持阅读截图](increments/minecraft-1.21.11-migration-20261111/workspace/run/npc-reaccept-20261119-clients/evidence/screenshots/a-held.png) · [讲台阅读截图](increments/minecraft-1.21.11-migration-20261111/workspace/run/npc-reaccept-20261119-clients/evidence/screenshots/a-lectern.png) · [未授权拒绝](increments/minecraft-1.21.11-migration-20261111/workspace/run/npc-reaccept-20261119-clients/evidence/b-denied.txt) · [文书场景服务端日志](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-reaccept-20261119-client-server.log) |
| B01 · 同一 NPC 多人会话 | A 能提出工作问题并收到公开回答。A 使用会话时 B 收到忙碌提示，A 退出后 B 可独立开启会话。原 NPC 死亡时 B 的对话窗口自动关闭。[工作问答](increments/minecraft-1.21.11-migration-20261111/workspace/run/npc-reaccept-20261119-talk/evidence/screenshots/a-work.png) · [忙碌提示](increments/minecraft-1.21.11-migration-20261111/workspace/run/npc-reaccept-20261119-talk/evidence/screenshots/b-busy.png) · [独立会话](increments/minecraft-1.21.11-migration-20261111/workspace/run/npc-reaccept-20261119-talk/evidence/screenshots/b-own.png) · [死亡关闭](increments/minecraft-1.21.11-migration-20261111/workspace/run/npc-reaccept-20261119-talk/evidence/b-death.txt) · [会话场景服务端日志](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-reaccept-20261119-talk-server.log) |

## B05 异常退出与恢复

在隔离测试世界观察原业务节点，完成一致性保存后立即强制终止进程，退出码 74 为故障注入的预期结果。每份快照在另一个进程重新加载。偿还样本从已真实结清的存档副本触发退出。**续办、库存、欠款及回执核验均达到本轮预期。** 写盘过程中突然断电、跨文件部分落盘未纳入本轮。

| 退出前节点 | 重启后核对 | 原始日志 |
| --- | --- | --- |
| 同意借粮 | 保留原双方人物、原协议与修订号。已接受、未交付时没有欠款。随后由原双方交付 2 份口粮，只产生一笔原欠款。 | [强制退出](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-reaccept-20261119-halt-accepted-b.log) · [重启通过](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-reaccept-20261119-check-accepted-c.log) |
| 承运人取货 | 恢复原承运人及其携带的 3 份煤，由原承运人完成一次交付。 | [强制退出](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-reaccept-20261119-halt-pickup.log) · [重启通过](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-reaccept-20261119-check-pickup.log) |
| 借粮已交付 | 两人及其背包数量保留，原欠款仍为 2 份。重复确认原交付回执不会再次移货或记账。 | [强制退出](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-reaccept-20261119-halt-delivered.log) · [重启通过](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-reaccept-20261119-check-delivered-b.log) |
| 原借款已清偿 | 原付款回执与原借款均保留，余额为 0。重放结清回执不会重复扣减。 | [强制退出](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-reaccept-20261119-halt-repaid-b.log) · [重启通过](increments/minecraft-1.21.11-migration-20261111/workspace/build/reports/npc-dialogue/npc-reaccept-20261119-check-repaid-c.log) |

## 原计划未结项

| 编号 | 状态 | 仍需的验收证据 |
| --- | --- | --- |
| A01 | 部分验证 | 原玩家身份在真实客户端重连后的会话延续。 |
| A14 | 部分验证 | 现有忙碌和工作连续性样本已通过，完整劳动与对话调度仍需观察。 |
| A21 | 依赖阻塞 | 有限冲突后的返乡已通过早期样本。其他战争类型需要原征召、正式复员与职责交接记录，才能验证身份、家庭与军事和民用职责的连续性。 |
| A24 | 部分验证 | 实际中文客户端问答和按钮已复核，完整台词和场景覆盖仍需验收。 |
| B03 | 部分验证 | 原 NPC 死亡关闭窗口已通过，实体替换和客户端重连组合待验证。 |
| B08 | 部分验证 | NPC 日常作息已覆盖，睡眠跳时、修改昼夜及未结义务的完整组合待验证。 |
| B10 | 部分验证 | 缺译文和权限拒绝的相关场景通过。完整缺模板、缺译文、权限信息缺失的组合仍缺逐项证据。 |
| B12 | 部分验证 | 社会开关已有对照。关闭期间保留未结义务、再次启用后续办且无重放的完整过程待验证。 |

A20 的人物、货物、义务连续性在本轮复工、存档回放与退出样本中通过。A22、B11 的长时运行结果沿用首次验收的 72,000 刻样本。本报告记录本轮新增证据与影响结论的未结项，其他逐项依据见首次验收矩阵。[首次验收全项记录](Sagadyssey_NPC语言与社会生活_验收报告_20261119_v0.1.md)

## 复验环境

使用迁移工作区的 `minecraft_version=1.21.11`。构建入口为 `test verifySocialSystem verifyProductionJar runGameTestServer`。强制恢复从本轮快照启动，打开 `phase4RequireRestart=true`，并用 `npcSocialCheckpoint=read` 重放原借粮回执。双客户端、强制退出夹具和测试世界均在隔离目录中运行。生产 JAR SHA-256 为 `c5ffd85c09c855703ab6db878b844a26349fe247fbdac8936a518ba0c4da1cbb`。[版本配置](increments/minecraft-1.21.11-migration-20261111/workspace/gradle.properties) · [本轮生产 JAR](increments/minecraft-1.21.11-migration-20261111/workspace/build/p4-social-20261113/libs/sagadyssey-1.9.0.jar)
