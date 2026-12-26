# EMI Patternizer Fix (`emi_patternizer_fix`)

[中文](#中文简介) | [English](#english)

---

## 中文简介

适用于 **Minecraft 1.21.1 (NeoForge 21.1.267)** 的 **[EMI Patternizer](https://modrinth.com/mod/emi-patternizer)**（[CurseForge](https://www.curseforge.com/minecraft/mc-mods/emi-patternizer)）修复与增强附属模组。

### 主要功能
- **自上而下的树状排序**：按深度升序排列（同层按分类决胜），让合成样板生成顺序更合理。
- **RS2 界面关闭保护**：防止在 Refined Storage 2 界面意外关闭时中断样板编码流程。
- **安全顺序编码**：支持失败处理与延迟提交缓存，避免编码异常污染状态。
- **溢出样板掉落**：背包已满时将多余样板安全掉落到玩家脚下，防止吞物品。

### 依赖
- `Minecraft 1.21.1`
- `NeoForge >= 21.1.267`
- `EMI`
- `EMI Patternizer`

### 构建方式
```powershell
.\gradlew.bat build
```

> 本地编译前请将 `emi_patternizer-1.1.3.jar` 与 `emi-1.1.24+1.21.1+neoforge.jar` 放入 `libs/` 目录。

### 许可证
本项目采用 [GNU LGPL 3.0](LICENSE) 协议开源。

---

## English

An addon for **[EMI Patternizer](https://modrinth.com/mod/emi-patternizer)** ([CurseForge](https://www.curseforge.com/minecraft/mc-mods/emi-patternizer)) on **Minecraft 1.21.1 (NeoForge 21.1.267)**.

### Key Features
- **Top-Down Tree Ordering**: Orders patterns by ascending depth with category tie-breaking.
- **RS2 Screen-Close Protection**: Prevents Refined Storage 2 screen closing from disrupting encoding.
- **Safe Sequential Encoding**: Adds failure handling and deferred cache commit.
- **Overflow Pattern Drop**: Drops overflow patterns safely at the player's feet instead of losing them.

### Dependencies
- `Minecraft 1.21.1`
- `NeoForge >= 21.1.267`
- `EMI`
- `EMI Patternizer`

### Build & Run
```powershell
.\gradlew.bat build
```

> Place `emi_patternizer-1.1.3.jar` and `emi-1.1.24+1.21.1+neoforge.jar` into `libs/` before building locally.

### License
Licensed under [GNU LGPL 3.0](LICENSE).
