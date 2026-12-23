import type { MessageDto, TokenUsage } from "~/types";

/** 门限只看最近一次有效请求的 Input，已含缓存，不含 Output。 */
export function getContextTokens(messages: MessageDto[]): number | null {
  return getLastAssistantUsage(messages)?.usage.promptTokens ?? null;
}

/** 进度与明细共用同一条请求。检查点可能插在保留的旧回复之前，须核对更新时间。 */
export function getLastAssistantUsage(messages: MessageDto[]) {
  let last: { message: MessageDto; usage: TokenUsage } | null = null;
  for (let index = messages.length - 1; index >= 0; index -= 1) {
    const message = messages[index];
    if (message.isContextCheckpoint) {
      if (!last) return null;
      const updatedAt = last.message.finishedAt ?? last.message.createdAt;
      return updatedAt > message.createdAt ? last : null;
    }
    if (last || message.role !== "ASSISTANT") continue;
    const usage = message.lastUsage ?? message.usage;
    if (usage) last = { message, usage };
  }
  return last;
}

/** 和 Android 一样先乘后除，未达 MAX 不提前显示 100%，超过 MAX 仍保留实际 token 数。 */
export function getContextUsagePercent(used: number, limit: number): number {
  if (limit <= 0) return 0;
  return Math.floor((Math.min(Math.max(used, 0), limit) * 100) / limit);
}

export function getContextUsageFraction(used: number, limit?: number | null): number {
  if (!limit || limit <= 0) return 0;
  return Math.min(Math.max(used / limit, 0), 1);
}

export function isContextLimitReached(
  used: number | null,
  maxTokens?: number | null,
): boolean {
  if (!maxTokens || maxTokens <= 0 || used == null) return false;
  return used >= maxTokens;
}

export function formatTokenCount(value: number): string {
  return value.toLocaleString();
}
