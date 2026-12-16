# PcClipboard: notes for agents

- Never run `m`/`lunch`/soong here to test: `tools/typecheck.sh` (README, "Tests"). Keep JVMs at -Xmx1.5g
  or less.
- SystemUI side: frameworks/base `pc`, `statusbar/pipeline/shared/ui/composable/ClipboardHistoryChip.kt`
  (the service name, `PanelToggle` and the `PanelWindow.EXTRA_*` names must match it).
- Tables over if/else (`ClipCopier.CLIPS`, `ENTRY_CONTENT`). Names start with an English verb or prefix.
- UI text: pt-BR in `res/values-pt`, English in `res/values`; what happened and what to do, no em dash, no
  design explanations.
- Commits: no AI attribution lines.
