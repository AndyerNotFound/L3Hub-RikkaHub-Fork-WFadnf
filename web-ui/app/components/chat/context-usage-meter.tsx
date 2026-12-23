import * as React from "react";
import { useTranslation } from "react-i18next";

import { Popover, PopoverContent, PopoverTitle, PopoverTrigger } from "~/components/ui/popover";
import {
  formatTokenCount,
  getContextUsageFraction,
  getContextUsagePercent,
  getLastAssistantUsage,
  isContextLimitReached,
} from "~/lib/context-usage";
import { cn } from "~/lib/utils";
import { useAppStore } from "~/stores";
import type { MessageDto, ProviderModel, TokenUsage } from "~/types";

const ALERT_FRACTION = 0.8;
const CRITICAL_FRACTION = 0.95;

interface ContextUsageMeterProps {
  messages: MessageDto[];
  model: ProviderModel | null;
  className?: string;
}

function meterColor(fraction: number): string {
  if (fraction >= CRITICAL_FRACTION) return "bg-destructive";
  if (fraction >= ALERT_FRACTION) return "bg-amber-500";
  return "bg-primary";
}

function MeterRow({
  label,
  used,
  limit,
}: {
  label: string;
  used: number;
  limit: number;
}) {
  const fraction = getContextUsageFraction(used, limit);
  const alert = fraction >= ALERT_FRACTION;

  return (
    <div className="flex items-center gap-2 text-[11px] leading-none">
      <span
        className={cn(
          "w-9 shrink-0 font-medium",
          alert ? "text-amber-600 dark:text-amber-500" : "text-muted-foreground",
        )}
      >
        {label}
      </span>
      <div className="bg-foreground/15 h-1.5 min-w-0 flex-1 overflow-hidden rounded-full">
        <div
          className={cn("h-full rounded-full transition-[width] duration-300", meterColor(fraction))}
          style={{ width: `${fraction * 100}%` }}
        />
      </div>
      <span
        className={cn(
          "shrink-0 font-mono tabular-nums",
          alert ? "text-amber-600 dark:text-amber-500" : "text-muted-foreground",
        )}
      >
        {formatTokenCount(used)} / {formatTokenCount(limit)} · {getContextUsagePercent(used, limit)}%
      </span>
    </div>
  );
}

function UsageDetails({ usage, limit }: { usage: TokenUsage; limit: number }) {
  const { t } = useTranslation("page");
  const cached = Math.min(usage.cachedTokens, usage.promptTokens);

  return (
    <div className="space-y-2 text-xs">
      <PopoverTitle className="text-sm">{t("context_meter.usage_title")}</PopoverTitle>
      <div className="text-muted-foreground flex items-center justify-between">
        <span>{t("context_meter.context_used")}</span>
        <span className="text-foreground font-mono tabular-nums">
          {formatTokenCount(usage.promptTokens)} / {formatTokenCount(limit)}
        </span>
      </div>
      {cached > 0 ? (
        <div className="text-muted-foreground flex items-center justify-between">
          <span>{t("context_meter.cached_tokens")}</span>
          <span className="text-foreground font-mono tabular-nums">
            {formatTokenCount(cached)}
          </span>
        </div>
      ) : null}
      <div className="text-muted-foreground flex items-center justify-between">
        <span>{t("context_meter.completion_tokens")}</span>
        <span className="text-foreground font-mono tabular-nums">
          {formatTokenCount(usage.completionTokens)}
        </span>
      </div>
    </div>
  );
}

function ContextUsageRing({
  used,
  maxTokens,
  absolute,
  children,
}: {
  used: number;
  maxTokens: number;
  absolute: boolean;
  children: React.ReactNode;
}) {
  const fraction = getContextUsageFraction(used, maxTokens);
  const percent = getContextUsagePercent(used, maxTokens);
  const label = absolute
    ? `${formatTokenCount(used)} / ${formatTokenCount(maxTokens)} · ${percent}%`
    : `${percent}%`;
  const strokeColor =
    fraction >= CRITICAL_FRACTION
      ? "stroke-destructive"
      : fraction >= ALERT_FRACTION
        ? "stroke-amber-500"
        : "stroke-primary";

  return (
    <Popover>
      <PopoverTrigger asChild>
        <button
          type="button"
          className="text-muted-foreground hover:bg-muted hover:text-foreground relative inline-flex size-8 shrink-0 items-center justify-center rounded-full transition"
          aria-label={label}
          title={label}
        >
          <svg className="absolute size-7 -rotate-90" viewBox="0 0 36 36">
            <circle className="stroke-foreground/15" cx="18" cy="18" r="15" fill="none" strokeWidth="3" />
            <circle
              className={cn("transition-[stroke-dashoffset] duration-300", strokeColor)}
              cx="18"
              cy="18"
              r="15"
              fill="none"
              strokeWidth="3"
              strokeLinecap="round"
              strokeDasharray={`${2 * Math.PI * 15}`}
              strokeDashoffset={`${2 * Math.PI * 15 * (1 - fraction)}`}
            />
          </svg>
          <span className="text-[9px] font-medium tabular-nums">{percent}</span>
        </button>
      </PopoverTrigger>
      <PopoverContent side="top" align="end" className="w-56">
        {children}
      </PopoverContent>
    </Popover>
  );
}

export function ContextUsageMeter({ messages, model, className }: ContextUsageMeterProps) {
  const { t } = useTranslation("page");
  const displaySetting = useAppStore((state) => state.settings?.displaySetting);
  const style = displaySetting?.contextMeterStyle ?? "BAR";
  const absolute = displaySetting?.contextMeterAbsolute ?? false;

  const last = React.useMemo(() => getLastAssistantUsage(messages), [messages]);
  const maxTokens = model?.maxContextTokens ?? null;

  if (!last || style === "OFF" || maxTokens == null || maxTokens <= 0) {
    return null;
  }

  const usedTokens = last.usage.promptTokens;
  const limitReached = isContextLimitReached(usedTokens, maxTokens);
  const details = <UsageDetails usage={last.usage} limit={maxTokens} />;

  if (style === "RING") {
    return (
      <ContextUsageRing
        used={usedTokens}
        maxTokens={maxTokens}
        absolute={absolute}
        children={details}
      />
    );
  }

  return (
    <Popover>
      <PopoverTrigger asChild>
        <button
          type="button"
          className={cn(
            "hover:bg-muted/60 w-full space-y-1 rounded-lg px-1 py-0.5 text-left transition-colors",
            className,
          )}
        >
          <MeterRow label="Input" used={usedTokens} limit={maxTokens} />
          {limitReached ? (
            <p className="text-destructive text-[11px] leading-tight">
              {t("context_meter.limit_reached")}
            </p>
          ) : null}
        </button>
      </PopoverTrigger>
      <PopoverContent side="top" align="start" className="w-56">
        {details}
      </PopoverContent>
    </Popover>
  );
}
