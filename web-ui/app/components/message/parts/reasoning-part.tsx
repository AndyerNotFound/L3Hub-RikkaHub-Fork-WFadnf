import * as React from "react";
import { ChevronDown, Brain } from "lucide-react";
import Markdown from "~/components/markdown/markdown";
import Think from "~/assets/think.svg?react";

interface ReasoningPartProps {
  reasoning: string;
  isFinished?: boolean;
}

export function ReasoningPart({ reasoning, isFinished = true }: ReasoningPartProps) {
  const [expanded, setExpanded] = React.useState(false);

  if (!reasoning) return null;

  return (
    <div className="rounded-md border border-muted bg-muted/30">
      <button
        type="button"
        className="flex w-full items-center gap-2 px-3 py-2 text-left text-sm text-muted-foreground hover:bg-muted/50"
        onClick={() => setExpanded(!expanded)}
      >
        <ChevronDown
          className={`h-4 w-4 transition-transform duration-200 ${expanded ? "" : "-rotate-90"}`}
        />
        <Think className="h-4 w-4" />
        <span>{isFinished ? "Thinking" : "Thinking..."}</span>
      </button>
      <div
        aria-hidden={!expanded}
        className="grid transition-all duration-200 ease-out"
        style={{ gridTemplateRows: expanded ? "1fr" : "0fr" }}
      >
        <div className="overflow-hidden">
          <div className="border-t border-muted px-3 py-2 text-sm text-muted-foreground">
            <Markdown content={reasoning} />
          </div>
        </div>
      </div>
    </div>
  );
}
