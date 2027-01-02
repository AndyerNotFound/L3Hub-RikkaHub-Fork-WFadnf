package me.rerere.rikkahub.data.ai.tools

private const val LABEL_ID_LENGTH = 8
private val LABEL_ID_SUFFIX = Regex("#[0-9a-f]{$LABEL_ID_LENGTH}$")

fun workspaceNameOfLabel(label: String): String = label.replace(LABEL_ID_SUFFIX, "")
