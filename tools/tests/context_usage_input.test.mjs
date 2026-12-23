import assert from "node:assert/strict";
import test from "node:test";

import {
  getContextTokens,
  getContextUsageFraction,
  getContextUsagePercent,
  getLastAssistantUsage,
  isContextLimitReached,
} from "../../web-ui/app/lib/context-usage.ts";

const at = (minute) => `2026-01-01T00:${String(minute).padStart(2, "0")}:00`;
const usage = (promptTokens, completionTokens = 0, extra = {}) => ({
  promptTokens,
  completionTokens,
  cachedTokens: 0,
  totalTokens: promptTokens + completionTokens,
  ...extra,
});
const reply = (minute, lastUsage, extra = {}) => ({
  id: `reply-${minute}`,
  role: "ASSISTANT",
  parts: [],
  createdAt: at(minute),
  lastUsage,
  ...extra,
});
const checkpoint = (minute) => ({
  id: `checkpoint-${minute}`,
  role: "USER",
  parts: [],
  createdAt: at(minute),
  isContextCheckpoint: true,
});

test("large Output does not reach compression or MAX when Input is below both", () => {
  const messages = [reply(1, usage(70_000, 40_000))];
  const input = getContextTokens(messages);

  assert.equal(input, 70_000);
  assert.equal(isContextLimitReached(input, 80_000), false);
  assert.equal(isContextLimitReached(input, 100_000), false);
  assert.equal(getContextUsageFraction(input, 100_000), 0.7);
});

test("only Input reaches compression and MAX at their inclusive boundaries", () => {
  for (const input of [79_999, 80_000, 99_999, 100_000, 100_001]) {
    const tokens = getContextTokens([reply(1, usage(input))]);
    assert.equal(isContextLimitReached(tokens, 80_000), input >= 80_000);
    assert.equal(isContextLimitReached(tokens, 100_000), input >= 100_000);
  }
});

test("the latest request wins over cumulative multi-step usage", () => {
  const messages = [reply(1, usage(7_500, 100), { usage: usage(90_000, 50_000) })];
  assert.equal(getContextTokens(messages), 7_500);
});

test("legacy messages fall back to their saved Input only", () => {
  const messages = [reply(1, null, { usage: usage(7_000, 40_000) })];
  assert.equal(getContextTokens(messages), 7_000);
});

test("cached reads and writes are already included in Input", () => {
  const messages = [reply(1, usage(80_000, 30_000, {
    cachedTokens: 60_000,
    cacheWriteTokens: 10_000,
  }))];
  assert.equal(getContextTokens(messages), 80_000);
  assert.equal(isContextLimitReached(getContextTokens(messages), 100_000), false);
});

test("zero Input does not inherit Output or an earlier request", () => {
  const messages = [reply(1, usage(100_000)), reply(2, usage(0, 200_000))];
  assert.equal(getContextTokens(messages), 0);
  assert.equal(isContextLimitReached(getContextTokens(messages), 100_000), false);
});

test("an unmeasured streaming reply retains the previous measured Input", () => {
  const messages = [reply(1, usage(20_000, 2_000)), reply(2, null)];
  assert.equal(getContextTokens(messages), 20_000);
  assert.equal(getLastAssistantUsage(messages).message, messages[0]);
});

test("the popover never revives stale usage from before a checkpoint", () => {
  const stale = reply(1, usage(70_000, 40_000), { usage: usage(120_000, 50_000) });
  for (const messages of [
    [stale, checkpoint(2)],
    [checkpoint(2), stale, reply(3, null)],
    [checkpoint(2), { ...stale, finishedAt: at(2) }],
    [checkpoint(2), reply(3, usage(10)), checkpoint(4)],
  ]) {
    assert.equal(getLastAssistantUsage(messages), null);
    assert.equal(getContextTokens(messages), null);
  }
});

test("a continued reply supplies the same zero Input and independent Output to details", () => {
  const measured = usage(0, 40_000);
  const continued = reply(1, measured, { finishedAt: at(3), usage: usage(90_000, 80_000) });
  const messages = [checkpoint(2), continued, reply(4, null)];
  assert.equal(getContextTokens(messages), 0);
  assert.equal(getLastAssistantUsage(messages).usage, measured);
});

test("percent matches Android, including fractional, near-limit and over-limit inputs", () => {
  for (const [input, percent] of [[0, 0], [29_000, 29], [70_999, 70], [99_999, 99], [100_000, 100], [150_000, 100]]) {
    assert.equal(getContextUsagePercent(input, 100_000), percent);
  }
  assert.equal(getContextUsagePercent(2_147_483_646, 2_147_483_647), 99);
});

test("missing usage stays unknown rather than reaching MAX", () => {
  for (const messages of [[], [reply(1, null)], [checkpoint(2)]]) {
    assert.equal(getContextTokens(messages), null);
    assert.equal(isContextLimitReached(getContextTokens(messages), 100_000), false);
  }
});

test("a new checkpoint invalidates earlier request Input", () => {
  const messages = [reply(1, usage(100_000, 20_000)), checkpoint(2)];
  assert.equal(getContextTokens(messages), null);
});

test("retained replies predating the checkpoint cannot trigger a second compression", () => {
  const messages = [checkpoint(2), reply(1, usage(100_000, 20_000))];
  assert.equal(getContextTokens(messages), null);
});

test("continued replies use refreshed Input after the checkpoint", () => {
  const messages = [checkpoint(2), reply(1, usage(2_500, 100), { finishedAt: at(3) })];
  assert.equal(getContextTokens(messages), 2_500);
});

test("a request must be newer than the checkpoint, not equal in time", () => {
  const messages = [checkpoint(2), reply(2, usage(100_000))];
  assert.equal(getContextTokens(messages), null);
});

test("a fresh post-checkpoint reply uses only its own Input", () => {
  const messages = [reply(1, usage(100_000)), checkpoint(2), reply(3, usage(1_900, 100))];
  assert.equal(getContextTokens(messages), 1_900);
});

test("Input thresholds leave Output, totals, and detailed usage unchanged", () => {
  const measured = Object.freeze(usage(70_000, 40_000, { cachedTokens: 30_000 }));
  const messages = [Object.freeze(reply(1, measured))];

  assert.equal(getContextTokens(messages), 70_000);
  assert.equal(getLastAssistantUsage(messages).usage, measured);
  assert.equal(measured.completionTokens, 40_000);
  assert.equal(measured.totalTokens, 110_000);
});

test("missing or invalid MAX never falls back to the context window", () => {
  for (const limit of [undefined, null, 0, -1]) {
    assert.equal(isContextLimitReached(100_000, limit), false);
    assert.equal(getContextUsageFraction(100_000, limit), 0);
  }
});
