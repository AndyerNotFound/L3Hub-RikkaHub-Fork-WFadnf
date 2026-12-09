package me.rerere.ai.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 工具定義都帶的框架欄位：模型用它要求只回傳結果的某個視圖。
 *
 * 它是結果的描述，不是工具的參數——[Tool.execute] 和 [Tool.needsApproval] 拿到的參數永遠不含這個鍵；
 * 工具照常執行一次，完整結果留在會話裡，只有發給模型的請求副本被替換成選中的視圖。
 */
const val RESULT_SELECTOR_KEY = "result_selector"

/**
 * 使用者能逐項勾選的結果查詢方式。
 *
 * 三種是外觀上的說法，落到選擇器 schema 上是兩種 mode：
 * - [LINE_RANGE] 行號（坐標）→ `line_range`
 * - [FIELD_MATCH] 字段匹配 → `line_match` + `field`
 * - [REGEX_MATCH] 正則匹配 → `line_match` + `regex`
 *
 * `json_pointer` 沒有對應的勾選項，只有工具沒被收窄時（[Tool.resultSelectorModes] 為 null）才提供。
 */
@Serializable
enum class ResultQueryMode {
    @SerialName("line_range")
    LINE_RANGE,

    @SerialName("field_match")
    FIELD_MATCH,

    @SerialName("regex_match")
    REGEX_MATCH,
    ;

    /** 序列化后写进设置里的名字；与 [name] 不同，读的时候两种都认。 */
    val wireName: String
        get() = when (this) {
            LINE_RANGE -> "line_range"
            FIELD_MATCH -> "field_match"
            REGEX_MATCH -> "regex_match"
        }

    companion object {
        /** 界面上的固定顺序，序列化与比较都按这一份走。 */
        val displayOrder: List<ResultQueryMode> = listOf(LINE_RANGE, FIELD_MATCH, REGEX_MATCH)

        /**
         * 读设置时用：既认序列化名（`line_range`），也认枚举名（`LINE_RANGE`）。
         *
         * 认不出的返回 null，调用方丢掉这一项——多出来的查询方式不会让整份设置读不出来。
         */
        fun fromName(raw: String?): ResultQueryMode? {
            val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return entries.firstOrNull { it.wireName == value }
                ?: entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
        }
    }
}

/** 每個工具定義外層共用的選擇器 schema；三種模式互斥，彼此的欄位不能混用。 */
val RESULT_SELECTOR_SCHEMA: JsonObject = buildJsonObject {
    put("type", "object")
    put(
        "description",
        "Select a bounded view of this tool's result. The tool still runs once. " +
            "Background dispatch results contain only a task handle; select output on a later read or inspect call.",
    )
    put(
        "properties",
        buildJsonObject {
            put("mode", buildJsonObject {
                put("type", "string")
                put("enum", buildJsonArray { add("json_pointer"); add("line_range"); add("line_match") })
                put("description", "Selection mode: json_pointer, line_range, or line_match.")
            })
            put("pointer", buildJsonObject {
                put("type", "string")
                put("description", "RFC 6901 JSON Pointer. Required for json_pointer.")
            })
            put("start_line", buildJsonObject {
                put("type", "integer")
                put("minimum", 1)
                put("description", "1-based inclusive first line. Required for line_range.")
            })
            put("end_line", buildJsonObject {
                put("type", "integer")
                put("minimum", 1)
                put("description", "1-based inclusive last line. Required for line_range.")
            })
            put("field", buildJsonObject {
                put("type", "string")
                put("minLength", 1)
                put("description", "Exact substring for line_match. Choose this or regex.")
            })
            put("regex", buildJsonObject {
                put("type", "string")
                put("minLength", 1)
                put(
                    "description",
                    "Linear-time regular expression for line_match, at most 256 UTF-8 bytes. Choose this or field.",
                )
            })
            put("ignore_case", buildJsonObject {
                put("type", "boolean")
                put("default", false)
                put("description", "Match field or regex without case sensitivity.")
            })
            put("part_index", buildJsonObject {
                put("type", "integer")
                put("minimum", 0)
                put("description", "Zero-based Text part to select. Required when a result has multiple content parts.")
            })
        },
    )
    put("required", buildJsonArray { add("mode") })
    put("additionalProperties", false)
}

/**
 * 按勾選的查詢方式生成選擇器 schema；一個都沒勾時回 null，表示不注入選擇器。
 *
 * 收窄之後 `mode` 的 enum 只剩勾過的那幾項，字段也一併裁掉：模型看不到沒開的鍵，就不會照著舊習慣去填。
 */
fun resultSelectorSchema(modes: Set<ResultQueryMode>): JsonObject? {
    if (modes.isEmpty()) return null
    val lineRange = ResultQueryMode.LINE_RANGE in modes
    val fieldMatch = ResultQueryMode.FIELD_MATCH in modes
    val regexMatch = ResultQueryMode.REGEX_MATCH in modes
    val lineMatch = fieldMatch || regexMatch
    val modeNames = buildList {
        if (lineRange) add("line_range")
        if (lineMatch) add("line_match")
    }
    val modeDescription = buildList {
        if (lineRange) add("line_range selects a 1-based inclusive line range")
        if (fieldMatch && regexMatch) add("line_match finds lines containing a field or matching a regex")
        if (fieldMatch && !regexMatch) add("line_match finds lines containing an exact field")
        if (!fieldMatch && regexMatch) add("line_match finds lines matching a regex")
    }.joinToString("; ", postfix = ".")

    return buildJsonObject {
        put("type", "object")
        put(
            "description",
            "Select a bounded view of this tool's result. The tool still runs once. " +
                "Background dispatch results contain only a task handle; select output on a later read or inspect call.",
        )
        put(
            "properties",
            buildJsonObject {
                put("mode", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray { modeNames.forEach { add(it) } })
                    put("description", modeDescription)
                })
                if (lineRange) {
                    put("start_line", buildJsonObject {
                        put("type", "integer")
                        put("minimum", 1)
                        put("description", "1-based inclusive first line. Required for line_range.")
                    })
                    put("end_line", buildJsonObject {
                        put("type", "integer")
                        put("minimum", 1)
                        put("description", "1-based inclusive last line. Required for line_range.")
                    })
                }
                if (fieldMatch) {
                    put("field", buildJsonObject {
                        put("type", "string")
                        put("minLength", 1)
                        put("description", "Exact substring for line_match.")
                    })
                }
                if (regexMatch) {
                    put("regex", buildJsonObject {
                        put("type", "string")
                        put("minLength", 1)
                        put(
                            "description",
                            "Linear-time regular expression for line_match, at most 256 UTF-8 bytes.",
                        )
                    })
                }
                if (lineMatch) {
                    put("ignore_case", buildJsonObject {
                        put("type", "boolean")
                        put("default", false)
                        put("description", "Match field or regex without case sensitivity.")
                    })
                }
                put("part_index", buildJsonObject {
                    put("type", "integer")
                    put("minimum", 0)
                    put("description", "Zero-based Text part to select. Required when a result has multiple content parts.")
                })
            },
        )
        put("required", buildJsonArray { add("mode") })
        put("additionalProperties", false)
    }
}

/** 給工具定義補上共用的選擇器屬性；工具自己的必填欄位與 `additionalProperties` 不變。 */
fun InputSchema.Obj.withResultSelector(schema: JsonObject = RESULT_SELECTOR_SCHEMA): InputSchema.Obj = InputSchema.Obj(
    properties = JsonObject(properties + (RESULT_SELECTOR_KEY to schema)),
    required = required?.filter { it != RESULT_SELECTOR_KEY },
)

/**
 * provider 發給模型的工具參數：工具自己的定義加上選擇器，新工具不必各自套一層。
 *
 * [Tool.resultSelectorModes] 為 null 時維持完整的選擇器（沒被使用者碰過的工具照舊）；
 * 空集合表示使用者一個查詢方式都沒勾，這次不注入選擇器，結果按默認回傳設定走。
 */
// 回傳型別刻意寫成 sealed 基底類別：provider 用多型序列化，才會寫出 `"type":"object"`
fun Tool.modelParameters(): InputSchema {
    val base = parameters() as? InputSchema.Obj ?: InputSchema.Obj(properties = JsonObject(emptyMap()))
    val modes = resultSelectorModes ?: return base.withResultSelector()
    val schema = resultSelectorSchema(modes) ?: return base
    return base.withResultSelector(schema)
}

/** 模型附在這次呼叫上的選擇器；沒有就回 null。 */
fun JsonElement.resultSelectorOrNull(): JsonElement? = (this as? JsonObject)?.get(RESULT_SELECTOR_KEY)

/** 工具實作看到的參數：除了框架的選擇器，其餘原樣保留。 */
fun JsonElement.withoutResultSelector(): JsonElement =
    if (this is JsonObject && RESULT_SELECTOR_KEY in this) JsonObject(this - RESULT_SELECTOR_KEY) else this
