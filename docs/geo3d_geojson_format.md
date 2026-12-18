# 3D GeoJSON 导入契约（v1，D2.5 第二包）

> 本文件是**对外契约**：任何工具链（QGIS 导出脚本 / 后端 / 手工编辑）只要按此产出文件，
> App 就能导入并按顶点高程落位。解析实现唯一入口：`core/geo3d/GeoJson3D.kt`。

## 1. 文件结构

```json
{
  "type": "FeatureCollection",
  "properties": {
    "name": "示例：3跨桥（设计纵断）",
    "elevation_source_type": "design",
    "vertical_datum": "bridge_deck_0"
  },
  "features": [
    {
      "type": "Feature",
      "properties": {
        "name": "桥面中心线",
        "id": "bridge-center",
        "elevation_source_type": "design",
        "vertical_datum": "bridge_deck_0"
      },
      "geometry": {
        "type": "LineString",
        "coordinates": [[114.305, 30.592, 0.0], [114.3050885, 30.5920765, 0.21]]
      }
    }
  ]
}
```

## 2. 字段规则

| 字段 | 位置 | 必填 | 取值 |
|---|---|---|---|
| `type` | 顶层 | 是 | 必须是 `FeatureCollection` |
| `features` | 顶层 | 是 | 非空数组 |
| `elevation_source_type` | 顶层 或 逐要素 | 是 | `ground` / `design` / `survey` |
| `vertical_datum` | 顶层 或 逐要素 | 是 | 非空字符串，说明"z 相对什么" |
| `name` | 逐要素 | 否 | 缺省为 `要素 N` |
| `id` | 逐要素 | 否 | 缺省为 `gj-N` |

逐要素优先于顶层：顶层写一次、个别要素覆盖，是最省事的写法。

## 3. 高程来源三类

| 值 | 含义 | 顶点 z | App 行为 |
|---|---|---|---|
| `ground` | 地面类（地表图斑） | 可选 | 走原**地面平面 + `GroundHeightUpdater`** 逻辑 |
| `design` | 设计类（图纸纵断 / BIM） | **必填** | **跳过** `GroundHeightUpdater`，按顶点 z 落位 |
| `survey` | 实测类（RTK 特征点） | **必填** | 同 `design` |

`design` / `survey` 的**每个顶点**都必须带 z。缺一个就**整份拒收**，不做"部分补 0"——
那会把桥面悄悄按地面画出来，症状是"导入成功但线是平的"，比导入失败难排查一个数量级。

## 4. z 的含义（基准约定）

`z` = **相对 `vertical_datum` 声明的那一点的高差**（米）。App 里绝对高程 =
`bridgeDatumAltM + z`，`bridgeDatumAltM` 是现场在桥面上标定一次的那个点的高程。

- 未标定 `bridgeDatumAltM` 时，z 被当作"离地高度"解释（`ArGroundResolver` 的兜底）；
- **平直桥**可以只用单一相对高度常数（所有顶点同一个 z），不强制顶点级纵断；
- 不用绝对高程（如 WGS84 椭球高）：那需要现场知道基准点的绝对高，而现场通常只知道"桥面比地面高多少"。

## 5. 坐标顺序

**`[经度, 纬度, 高程]`** —— 与 KML 的 `lon,lat,alt` 同序，**不是** `lat,lon`。
（GeoJSON 标准即此序；写反了图会跑到地球另一侧，不会报错。）

## 6. 几何类型

| 类型 | `coordinates` 层级 | 备注 |
|---|---|---|
| `Point` | **单个坐标** `[lon,lat,z]` | 注意不是 `[[lon,lat,z]]` |
| `LineString` | 坐标数组 | AR 画开放折线 |
| `Polygon` | 环的数组，外环在第一位 | 洞不参与 PIP 扣除（与 KML 同取舍） |
| `MultiPolygon` | 多边形数组 | **只取第一个多边形的外环**，并记一条 warning |

## 7. 拒收与提示

解析失败时抛 `IllegalArgumentException`，消息**直接给现场看**（不是统一"无法识别的文件"）。
常见消息：

- `只支持 FeatureCollection（当前 type=...）`
- `第 N 个要素缺少 elevation_source_type（可选值 ground/design/survey）`
- `第 N 个要素缺少 vertical_datum（z 相对什么必须写明）`
- `第 N 个要素是 设计类（design），每个顶点都必须带高程 z`
- `第 N 个要素几何类型 XXX 不支持（支持 Point/LineString/Polygon/MultiPolygon）`

## 8. 明确不做（本包）

- QGIS 导出工具链（P1）
- 后端 / Portal 下发（P2）
- App 运行时贴地 / drape / 栅格依赖（运行时零 drape 是设计前提）
