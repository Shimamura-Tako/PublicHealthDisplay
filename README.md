# Public Health Display - 美观、可自定义的玩家头顶信息显示，不止血量

## 简要功能介绍

Public Health Display（简称 PHD）提供在玩家头顶显示其血量、饥饿值、饱和度、盔甲值的功能，支持通过配置和指令自定义体验，还能通过修改纹理文件来修改显示的外观。

### 显示模式

PHD 提供三种显示模式和一种兼容选项。

- 模式1：信息在玩家头顶的玩家名上方显示。可能与修改玩家名称显示的插件不兼容。
- 模式2：在玩家名下方仅显示一排。按生命值、饥饿值与饱和度、盔甲值的顺序选取第一项可见数值，最多显示前 10 个图标。
- 模式3：信息在玩家头顶的玩家名上方显示，通过发包展示实体显示。
- 兼容开关：`/phd mode nopack` 允许玩家在不安装资源包的情况下显示血量信息。

<img src="image/mode1.png" alt="模式1" style="width: 240px; height: auto;">
<img src="image/mode2.png" alt="模式2" style="width: 240px; height: auto;">
<img src="image/mode3.png" alt="模式3" style="width: 240px; height: auto;">

<img src="image/nopack1.png" alt="兼容模式1" style="width: 240px; height: auto;">
<img src="image/nopack1.png" alt="兼容模式2" style="width: 240px; height: auto;">
<img src="image/nopack3.png" alt="兼容模式3" style="width: 240px; height: auto;">

### 显示效果

PHD 允许服务器管理员自定义显示哪些信息可以被显示，以及一些显示效果。

```yaml
# Rows from top to bottom. Saturation is drawn on the food icons.
# 从上到下的显示顺序。饱和度叠加在饥饿值图标上。
display:
  # Health and absorption hearts / 生命值与吸收生命
  health: true
  # Food level / 饥饿值
  hunger: true
  # Saturation outline / 饱和度轮廓
  saturation: true
  # Armor points / 盔甲值
  armor: true

effects:
  # Low health and depleted saturation shake / 低血量和饱和度耗尽时的抖动
  shake: true
  # Damage and healing flashes / 受伤和回血时的闪光
  flash: true
```

### 玩家切换显示

玩家可以通过命令 `/phd toggle <self|others>` 切换自己和其他玩家的信息显示。

## 快速开始

PHD 需要 Java 21，最低支持 1.20.6。

1. 将插件 JAR 放入服务器的 plugins 目录并启动服务器。
2. 默认的 `fancy` 模式需要客户端启用 `plugins/PublicHealthDisplay/output/output.zip` 资源包。可以将这个 zip 的目录添加至你所使用的其他资源包管理插件中，如 CraftEngine 或 ResourcePackManager，也可以在 `config.yml` 中配置并使用 PHD 自带的资源包托管。

## 开源协议

PHD 采用 [AGPL v3.0 开源协议](LICENSE)。

## 支持我们的插件

您可以在[**爱发电**](https://afdian.com/item/e6e5bc96047911f28ab252540083324c)或与作者联系以购买插件的高级版，来支持本插件。

高级版内容与基础版**完全相同**，但您可以获得售后群支持，并且您的名字会显示在 `/phd sponsors` 里。

## AI 生成内容披露

本插件使用 GPT 系列模型辅助创作。
