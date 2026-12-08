# Vendored LLL-Agent runtime

- Upstream: https://github.com/AndyerNotFound/LLL-Agent
- Source revision: `192f7945e4770eaef574df069166318edb870827`
- Vendored package: `rust/agent-loop`
- Integration patches in this tree: the bridge `TurnEnd` frame also reports `retries` and per-run `compaction` reports; see L3Hub batch 1 changes.

To refresh the package, copy the tracked `rust/agent-loop` files from the selected upstream revision and reapply the integration patches. Keep the upstream AGPL project license at `vendor/lll-agent/LICENSE` and the crate MIT license at `vendor/lll-agent/rust/agent-loop/LICENSE`.
