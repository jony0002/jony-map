# JonyMap

> fork: JonyMap 基线 = jony-field-camera 0.8.13(73) / `9653af7`（docs 封板提交），2026-12-18 R58 分叉 / R59 修订；账本 R 号独立（本仓从 R1 起）。

地图软件大整改项目（地图首屏 / 图层库与大数据加载 / 点线面编辑 / RTK UI）。
旧项目 `jony-field-camera`（`D:\work\JONY外业相机`）已封板为「轻量外业相机」（0.8.13(73)，只做相机链小修）。

## 块顺序（已拍）

1. **块1** 首屏 / 入口 / 采集骨架 / 图层管理底部
2. **块2a** 图层库 / 缓存（导入一次 + SQLite 三表派生缓存）
3. **块3** L1 手绘（新增点/线/面最小闭环）
4. **块3b** 轨迹 / GNSS
5. **块2b** O-15 AR 加载策略
6. **块4** RTK UI 纸面（编码归主研发）

每块先出「最小变更面 + 单测清单」交用户确认后再落码。

## 构建

```
JAVA_HOME="D:/Program Files/Android/Android Studio/jbr" ./gradlew --offline --no-watch-fs \
  -Pkotlin.compiler.execution.strategy=in-process \
  -Dorg.gradle.jvmargs="-Xmx2048m -Dfile.encoding=GBK" testDebugUnitTest
```

- `applicationId = com.jony.map`（与相机版同机共存）；`namespace` 暂留 `com.example.xiaofucamera`（包名迁移另立项）
- 版本：`1.0.0(1)` 起；签名沿用 `D:/work/keys/jony-field-camera.jks`
- 文档入口：`docs/文档索引.md`；账本：`docs/decisions.md`；批次号：`docs/目录注册表.md`
