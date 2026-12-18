package com.example.xiaofucamera.core.label

/**
 * 标注模板：把 `{字段}` 占位拆成"字面量 + 变量"两段序列（r53）。
 *
 * 语法（有意保持极简，不引入表达式引擎）：
 * - `{FID}` → 变量 `FID`，取 `MapFeature.extendedData["FID"]`；
 * - `{{` / `}}` → 转义成单个花括号（属性值里本身带花括号时用得上）；
 * - `{}`、`{ }`、未闭合的 `{` → 一律按字面量处理（不抛异常、不吞字符）。
 *
 * 为什么不用正则直接 `String.replace`：字段名是用户数据，含特殊字符时
 * 正则会误伤；而且这里需要**变量清单**（导入后要提示"模板引用了哪些字段"），
 * 分词一次拿到，比事后反查可靠。
 */
class LabelTemplate private constructor(
    val segments: List<Segment>,
) {

    sealed interface Segment {
        data class Literal(val text: String) : Segment
        data class Variable(val name: String) : Segment
    }

    /** 模板引用到的变量名（按出现顺序去重）。 */
    val variables: List<String> = segments
        .filterIsInstance<Segment.Variable>()
        .map { it.name }
        .distinct()

    /**
     * 用字段表渲染。
     *
     * 缺失字段**留空**（不是保留 `{X}` 原文）：渲染结果为空时上层跳过整条标注，
     * 避免把未填充的模板画到地图上误导现场。
     */
    fun render(values: Map<String, String>): String {
        if (segments.isEmpty()) return ""
        val sb = StringBuilder()
        segments.forEach { segment ->
            when (segment) {
                is Segment.Literal -> sb.append(segment.text)
                is Segment.Variable -> sb.append(values[segment.name] ?: "")
            }
        }
        return sb.toString()
    }

    companion object {

        private const val OPEN = '{'
        private const val CLOSE = '}'

        fun parse(raw: String?): LabelTemplate {
            if (raw.isNullOrEmpty()) return LabelTemplate(emptyList())
            val segments = ArrayList<Segment>()
            val literal = StringBuilder()

            fun flushLiteral() {
                if (literal.isNotEmpty()) {
                    segments += Segment.Literal(literal.toString())
                    literal.setLength(0)
                }
            }

            var i = 0
            while (i < raw.length) {
                val c = raw[i]
                when {
                    // 转义：{{ → {，}} → }
                    c == OPEN && i + 1 < raw.length && raw[i + 1] == OPEN -> {
                        literal.append(OPEN)
                        i += 2
                    }
                    c == CLOSE && i + 1 < raw.length && raw[i + 1] == CLOSE -> {
                        literal.append(CLOSE)
                        i += 2
                    }
                    c == OPEN -> {
                        val close = raw.indexOf(CLOSE, i + 1)
                        val name = if (close > i) raw.substring(i + 1, close).trim() else ""
                        if (close > i && name.isNotEmpty()) {
                            flushLiteral()
                            segments += Segment.Variable(name)
                            i = close + 1
                        } else if (close > i) {
                            // `{}` / `{ }`：不是合法变量，按字面量原样保留
                            literal.append(raw, i, close + 1)
                            i = close + 1
                        } else {
                            // 未闭合的 `{`：字面量
                            literal.append(c)
                            i++
                        }
                    }
                    else -> {
                        literal.append(c)
                        i++
                    }
                }
            }
            flushLiteral()
            return LabelTemplate(segments)
        }
    }
}
