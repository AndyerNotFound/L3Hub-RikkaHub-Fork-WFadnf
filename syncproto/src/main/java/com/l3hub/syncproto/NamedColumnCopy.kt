package com.l3hub.syncproto

/**
 * Room 校验列集合，不保证物理顺序。原版升级库的 folder_id、config 在 workspace_cwds
 * 前面，新建库恰好相反。两端必须按同一份列名读写；缺列时让外层事务回滚，不能静默丢字段。
 */
fun DeltaSync.Session.copyRowsByName(source: String, table: String, where: String = "") {
    require(source == "backup" || source == "delta")
    val name = quoteIdentifier(table)
    fun columns(schema: String): List<String> = query("PRAGMA $schema.table_info($name)").use { rows ->
        buildList {
            while (rows.moveToNext()) add(checkNotNull(rows.string(1)))
        }
    }

    val target = columns("main")
    check(target.isNotEmpty() && target.toSet() == columns(source).toSet()) {
        "Column mismatch for $table between main and $source"
    }
    val fields = target.joinToString(", ", transform = ::quoteIdentifier)
    val filter = if (where.isEmpty()) "" else " WHERE $where"
    exec("INSERT OR IGNORE INTO main.$name ($fields) SELECT $fields FROM $source.$name$filter")
}

private fun quoteIdentifier(name: String): String = "`${name.replace("`", "``")}`"
