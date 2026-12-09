package me.rerere.ai.core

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

/** 給工具定義補上共用的選擇器屬性；工具自己的必填欄位與 `additionalProperties` 不變。 */
fun InputSchema.Obj.withResultSelector(): InputSchema.Obj = InputSchema.Obj(
    properties = JsonObject(properties + (RESULT_SELECTOR_KEY to RESULT_SELECTOR_SCHEMA)),
    required = required?.filter { it != RESULT_SELECTOR_KEY },
)

/** provider 發給模型的工具參數：工具自己的定義加上共用的選擇器，新工具不必各自套一層。 */
// 回傳型別刻意寫成 sealed 基底類別：provider 用多型序列化，才會寫出 `"type":"object"`
fun Tool.modelParameters(): InputSchema =
    (parameters() as? InputSchema.Obj ?: InputSchema.Obj(properties = JsonObject(emptyMap())))
        .withResultSelector()

/** 模型附在這次呼叫上的選擇器；沒有就回 null。 */
fun JsonElement.resultSelectorOrNull(): JsonElement? = (this as? JsonObject)?.get(RESULT_SELECTOR_KEY)

/** 工具實作看到的參數：除了框架的選擇器，其餘原樣保留。 */
fun JsonElement.withoutResultSelector(): JsonElement =
    if (this is JsonObject && RESULT_SELECTOR_KEY in this) JsonObject(this - RESULT_SELECTOR_KEY) else this
