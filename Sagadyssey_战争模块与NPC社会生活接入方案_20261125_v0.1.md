# Sagadyssey 战争模块与 NPC 社会生活接入方案

2026-11-25 · v0.1 · Minecraft 1.21.11 · 基于本地战争 PR #5（338bf53）

## 接入结论

**首批用同一名村民走完受邀服役、民事交接、正式复员、实际归家与复工，作为社会系统 A21 的验收场景。** 战争模块已经有本人同意、军籍、劳动占用、装备和军饷记录。接入重点是把这些记录交给现有的家庭、排程和对话系统使用，并补齐能跨重启核对的实际到家记录。现有有限冲突也已有实体到家证据，可以继续使用原记录。[原实施计划](Sagadyssey_NPC语言与社会生活实施计划_20261112_v0.1.md) · [上轮复验](Sagadyssey_NPC语言与社会生活_验收报告_20261119_v0.2.md) · [军役状态机](increments/github-sync-20261118/workspace/src/main/java/com/jgeted/sagadyssey/social/war/domain/WarMobilization.java) · [有限冲突到家记录](increments/minecraft-1.21.11-migration-20261111/workspace/src/main/java/com/jgeted/sagadyssey/social/combat/NaturalConflictData.java)

战争代码在本地 GitHub 检出和 `origin/main`。日常的 1.21.11 开发工作区尚无 `social/war` 包。战争 PR 新增或修改的 Java 文件中，两边都存在的 49 个文件均有文本差异。这些差异集中涉及 NPC、调度、权限、物资转移和存档，需要逐处合并。本轮完成了源码核对与接入设计，尚未合并或运行联合构建。[战争检出版本配置](increments/github-sync-20261118/workspace/gradle.properties) · [开发工作区版本配置](increments/minecraft-1.21.11-migration-20261111/workspace/gradle.properties)

## 同一名村民如何服役和返乡

以已有原雇主、家庭、工作地和私人物资的矿工为首个样本。玩家通过战争模块原有提议进入服役流程。矿工先交付手上已采出的货，随后才进入军役。家属可询问已获知的近况。复员后，原矿工在原世界沿实际路线到家，休整后按当前有效的原职权复工。

| 环节 | 接入方式 |
| --- | --- |
| 同意与交接 | 保留 `WarMusterRuntime` 原有提议、本人决定、权限和期限。复用 `WarCivilResponsibilities` 与现有义务检查。对教区抄写、建设或实际携货，确认原任务能结清或由有权接手者接收，再由 `WarLaborAdapter` 申请唯一的 `WorkCommitment`。普通家庭债务留在原账本。正在承担实物交接、有效任职或照料职责时，按原业务判定是否等候或交接。[军役提议与退役入口](increments/github-sync-20261118/workspace/src/main/java/com/jgeted/sagadyssey/social/war/adapter/minecraft/WarMusterRuntime.java) · [民事职责检查](increments/github-sync-20261118/workspace/src/main/java/com/jgeted/sagadyssey/social/war/adapter/minecraft/WarCivilResponsibilities.java) · [居民原义务检查](increments/minecraft-1.21.11-migration-20261111/workspace/src/main/java/com/jgeted/sagadyssey/social/household/ResidentWorkMigrationData.java) |
| 服役期间 | 让战争和民事 AI 共用同一份劳动占用。等待接管和正在服役时，按战争侧现有占用规则停止发出冲突的民事主工作。保留进食、受伤与必要休息的原数据。家属、雇主和教区各自从已有户籍、权利与排程获得可见状态。[共享劳动接管](increments/github-sync-20261118/workspace/src/main/java/com/jgeted/sagadyssey/social/war/adapter/minecraft/WarLaborAdapter.java) · [工作占用查询](increments/github-sync-20261118/workspace/src/main/java/com/jgeted/sagadyssey/social/work/WorkCommitmentRuntime.java) · [本地民事调度](increments/minecraft-1.21.11-migration-20261111/workspace/src/main/java/com/jgeted/sagadyssey/npc/brain/execution/NpcBrainRuntime.java) |
| 正式复员 | 战争侧完成原军用货物与工程交接、借用装备归还和劳动释放。以可回读的 `RELEASED`、`RELEASE_LABOR` 和已持久化的军籍结束记录为证据，查验原 `ACTIVATE` 回执，区分服役过的返乡者和动员前就取消的人。复员申请、战事结束、个人劳动释放各有独立状态。关闭发饷并保留原欠饷金额，欠饷可继续追讨。[交接与复员顺序](increments/github-sync-20261118/workspace/src/main/java/com/jgeted/sagadyssey/social/war/adapter/minecraft/WarMusterRuntime.java) · [动员阶段与回执](increments/github-sync-20261118/workspace/src/main/java/com/jgeted/sagadyssey/social/war/domain/WarMobilization.java) · [供给与军饷适配](increments/github-sync-20261118/workspace/src/main/java/com/jgeted/sagadyssey/social/war/adapter/minecraft/WarProvisionAdapter.java) |
| 到家与复工 | 由社会侧用人物 ID 找回原身体和当前有效户籍，复用生活导航，实际走到登记住处才确认到家。卸载后续走。死亡、失踪、住址失效或路径不通时保留待处理原因。以原军役编号和人物作为到家处理的去重依据。已正式释放但未到家的过渡期只安排返乡和基本生活。实际到家后再按伤病和当前职权安排复工。[生活计划与回家动作](increments/minecraft-1.21.11-migration-20261111/workspace/src/main/java/com/jgeted/sagadyssey/npc/brain/life/LifePlanProvider.java) · [现有家庭归家证据](increments/minecraft-1.21.11-migration-20261111/workspace/src/main/java/com/jgeted/sagadyssey/social/combat/NaturalConflictData.java) |

## 社会和语言怎样跟上

- **家庭能感受到有据可查的变化。** 服役造成的空班由原工作计划体现。少一名工人确实影响交付时，雇主才提到延误。家庭库存真的不足时，沿用现有买粮或邻里互助规则。接到本人消息的家属可以谈近况，实际见到他到家后才说他已经回来。[NPC 对话](increments/minecraft-1.21.11-migration-20261111/workspace/src/main/java/com/jgeted/sagadyssey/npc/identity/NpcDialogue.java) · [邻里互助](increments/minecraft-1.21.11-migration-20261111/workspace/src/main/java/com/jgeted/sagadyssey/social/household/NeighborAidService.java)
- **同一事件按消息来源和权限表达。** 本人可讲亲历，收到消息的家属可转述，获准查阅者可读相应文书。陌生人通过公告或当面听说，受限军籍、欠饷明细和个人伤情沿用原有权限。首次接入先做离岗、待归、到家几类表达。公告和教区文书接入已有来源、读写权限及翻译流程。[信息来源与转述](increments/minecraft-1.21.11-migration-20261111/workspace/src/main/java/com/jgeted/sagadyssey/knowledge/KnowledgeStateData.java) · [文书权限与译读](increments/minecraft-1.21.11-migration-20261111/workspace/src/main/java/com/jgeted/sagadyssey/social/religion/life/ChurchLifeService.java)
- **区分界面刷新和业务完成。** `WarDutyChangedEvent` 依赖已加载的原 NPC，现有用途是刷新外观。社会侧查询已经持久化的军籍、动员和劳动回执，重启后依据同一记录恢复。一个人的复员、到家、发饷分别按各自回执确认，写入失败或原记录不一致时继续待核对。[军务刷新事件](increments/github-sync-20261118/workspace/src/main/java/com/jgeted/sagadyssey/social/war/adapter/minecraft/WarDutyChangedEvent.java) · [军籍持久化状态](increments/github-sync-20261118/workspace/src/main/java/com/jgeted/sagadyssey/social/war/application/WarMusterBook.java)

## 合流顺序

| 顺序 | 工作与通过条件 |
| --- | --- |
| 1 · 合入同一构建 | 以日常 1.21.11 开发工作区为基线，合入战争包、持久化、共享劳动与供给代码和所需资源。优先逐处合并 `NpcBase`、`NpcBrainRuntime`、`NpcSchedulePlanner`、`ServiceRelationshipData`、`TransferService`、`NpcLodRuntime`。把包装、客户端注册和 GameTest 入口一起纳入构建。发布前在同一服务器联机验证现有协议 28 的对话及书籍，以及战争自己的地图和管理通道。[社会网络入口](increments/minecraft-1.21.11-migration-20261111/workspace/src/main/java/com/jgeted/sagadyssey/core/network/SagadysseyNetworking.java) · [战争管理通道](increments/github-sync-20261118/workspace/src/main/java/com/jgeted/sagadyssey/social/war/adapter/minecraft/v1_21_11/WarManagementNetwork12111.java) · [战争地图通道](increments/github-sync-20261118/workspace/src/main/java/com/jgeted/sagadyssey/social/war/adapter/minecraft/v1_21_11/WarMapNetwork12111.java) |
| 2 · 跑通 A21 | 在战争侧矿工回归基础上加原家庭、实际归家路径、一次卸载或独立进程重启、服役中的一项民事义务和至少一个权限对照。逐段核对人物、身体、户籍、装备与操作编号。原军权失效后，旧军令无法再次调动此人。原岗位只恢复一次，借用装备、货物和工资无重复结算。[战争侧民事复工测试](increments/github-sync-20261118/workspace/src/main/java/com/jgeted/sagadyssey/social/war/adapter/minecraft/WarCivilRecoveryGameTests.java) |
| 3 · 接上玩家可见反馈 | 在同一普通生存世界接入家庭问候、可查来源和合法述职。运行已有有限冲突及协议 28 的文书保密回归，再测两名实际客户端所见不同。加载社会旧档和战争测试旧档副本，确认旧记录能继续查询及履行。在关闭 NPC 社会活动时继续处理既有义务，重新开启后核对回执无重复。 [上轮验收范围](Sagadyssey_NPC语言与社会生活_验收报告_20261119_v0.2.md) |

## A21 验收条件

战争侧已有独立测试验证矿工在退役后恢复原工作，保留原雇主、工区、私人物资，复员回放不会二次发饷。联合验收还须用同一人物在普通生存世界现场验证**军权退出、实物归还、真实到家、原职权复工**。同时覆盖未成功入伍、军需未交接、欠饷、归途卸载、家属或雇主消息权限不同这几种分支。完成该链路后，A21 的整体验收据实更新。[战争侧独立测试断言](increments/github-sync-20261118/workspace/src/main/java/com/jgeted/sagadyssey/social/war/adapter/minecraft/WarCivilRecoveryGameTests.java) · [A21 验收口径](Sagadyssey_NPC语言与社会生活实施计划_20261112_v0.1.md)
