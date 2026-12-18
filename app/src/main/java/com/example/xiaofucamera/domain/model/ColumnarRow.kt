package com.example.xiaofucamera.domain.model

/**
 * 属性列存（r56b）：一层的所有要素**共享**一张表，每行只是一个下标。
 *
 * ## 为什么
 *
 * `MapFeature.extendedData` 原来是每要素一个 `LinkedHashMap`：1 万要素 × 24 字段 =
 * 24 万个 `Node`（每个 32~40 字节）+ 1 万张哈希表数组，而值本身大量重复
 * （`DLMC` 只有 20 类、`SJMC` 只有 5 类）。列存把重复值收进 [pool] 只存一份，
 * 每行只留一串 `Int` 下标，缺失用 `-1` 表示。
 *
 * ## 调用点为什么不改
 *
 * [ColumnarRow] 实现了 `Map<String, String>`，`extendedData[field]` 语义完全不变
 * （`LabelRenderer` / `SymbolResolver` / `ArchivePathResolver` / 属性面板都不需要改）。
 * 唯一的代价：`entries` / `keys` / `values` 这类**遍历**接口要现场物化——单行展示
 * 无所谓，每帧每要素整表物化不行（见 r56a 报告 §6.2，r56d 处理）。
 *
 * ## 不变式
 *
 * - `fields[i]` 对应 `columns[i]`，两表等长；
 * - `columns[i][row]` 是 [pool] 下标，`-1` = 该行没有这个字段；
 * - 表构造后**只读**，多行共享同一实例，因此不需要任何同步。
 */
class ColumnarTable internal constructor(
    /** 列名，顺序 = 首次出现顺序（与旧 `LinkedHashMap` 的迭代顺序一致）。 */
    val fields: List<String>,
    /** 全层共享字符串池。 */
    val pool: List<String>,
    /** 每字段一条下标数组，长度 = [rowCount]。 */
    val columns: List<IntArray>,
) {

    /** 行数（= 要素数）。列不存在时为 0（纯几何图层不会走到这里）。 */
    val rowCount: Int = columns.firstOrNull()?.size ?: 0

    init {
        require(fields.size == columns.size) {
            "字段数与列数不一致：${fields.size} vs ${columns.size}"
        }
        columns.forEachIndexed { i, column ->
            require(column.size == rowCount) {
                "第 $i 列长度 ${column.size} 与行数 $rowCount 不一致"
            }
        }
    }

    /** 字段名 → 列下标，O(1) 查字段。 */
    private val fieldIndex: Map<String, Int> =
        fields.withIndex().associate { (i, name) -> name to i }

    /** 取某行某字段的值；字段不存在或该行缺失返回 null。 */
    fun valueOf(row: Int, field: String): String? {
        val column = fieldIndex[field] ?: return null
        val poolIndex = columns[column][row]
        return if (poolIndex < 0) null else pool[poolIndex]
    }

    /** 该行有哪些字段有值（顺序 = [fields] 顺序）。 */
    fun fieldNamesOf(row: Int): List<String> {
        val names = ArrayList<String>(fields.size)
        for (i in fields.indices) {
            if (columns[i][row] >= 0) names.add(fields[i])
        }
        return names
    }

    /** 包成一行；[index] 越界由数组访问自然抛出。 */
    fun row(index: Int): ColumnarRow = ColumnarRow(this, index)

    companion object {
        /**
         * 把一组属性表列式化。**返回 null** 表示这批行没有任何属性
         * （纯几何图层），调用方应保留原样，不要造一张空表。
         *
         * 内存上刻意逐字段建表：`valueIndex` 只保留**一个字段**的映射，
         * 建完一列就丢，峰值是「最大单列去重值数」而不是「全表去重值数」。
         */
        fun from(rows: List<Map<String, String>>): ColumnarTable? {
            if (rows.isEmpty()) return null
            val fieldOrder = LinkedHashSet<String>()
            for (row in rows) fieldOrder.addAll(row.keys)
            if (fieldOrder.isEmpty()) return null

            val fields = fieldOrder.toList()
            val columns = ArrayList<IntArray>(fields.size)
            val pool = ArrayList<String>()
            for (field in fields) {
                val column = IntArray(rows.size) { -1 }
                val valueIndex = HashMap<String, Int>()
                for (i in rows.indices) {
                    val value = rows[i][field] ?: continue
                    val existing = valueIndex[value]
                    if (existing != null) {
                        column[i] = existing
                    } else {
                        val index = pool.size
                        pool.add(value)
                        valueIndex[value] = index
                        column[i] = index
                    }
                }
                columns.add(column)
            }
            return ColumnarTable(fields, pool, columns)
        }
    }
}

/**
 * 列存的一行，实现 `Map<String, String>` 以保持 `extendedData` 的调用语义不变。
 *
 * 只读：所有写操作都抛 [UnsupportedOperationException]（`Map` 接口本身没有写方法，
 * 调用方要么 `get`，要么 `+` 出新的普通 Map）。
 */
class ColumnarRow(
    val table: ColumnarTable,
    val rowIndex: Int,
) : Map<String, String> {

    override val size: Int
        get() = table.columns.count { it[rowIndex] >= 0 }

    override fun isEmpty(): Boolean = size == 0

    override fun containsKey(key: String): Boolean = table.valueOf(rowIndex, key) != null

    override fun containsValue(value: String): Boolean =
        table.columns.indices.any { i ->
            val poolIndex = table.columns[i][rowIndex]
            poolIndex >= 0 && table.pool[poolIndex] == value
        }

    override fun get(key: String): String? = table.valueOf(rowIndex, key)

    override val keys: Set<String>
        get() = LinkedHashSet(table.fieldNamesOf(rowIndex))

    override val values: Collection<String>
        get() = table.fieldNamesOf(rowIndex).map { table.valueOf(rowIndex, it)!! }

    override val entries: Set<Map.Entry<String, String>>
        get() {
            val result = LinkedHashMap<String, String>(table.fields.size)
            for (i in table.fields.indices) {
                val poolIndex = table.columns[i][rowIndex]
                if (poolIndex >= 0) result[table.fields[i]] = table.pool[poolIndex]
            }
            return result.entries
        }

    /**
     * 同一张表的同一行直接比下标（快路径）；其余情况一律走 `Map` 语义。
     *
     * 注意**不能**用「不同行就返回 false」来抄近路：`Map` 的 equals 契约是「内容相同即
     * 相等」，两行属性值恰好一样时必须相等（`MapFeature` 是 data class，属性表参与
     * `equals`，破了这条会让 `distinct` / 断言出现难以解释的差异）。
     */
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other is ColumnarRow && table === other.table && rowIndex == other.rowIndex) {
            return true
        }
        if (other !is Map<*, *>) return false
        return entries == other.entries
    }

    override fun hashCode(): Int = entries.hashCode()

    override fun toString(): String = "ColumnarRow(row=$rowIndex, values=$entries)"
}
