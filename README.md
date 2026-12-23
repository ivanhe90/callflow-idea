# CallFlow for IntelliJ IDEA

[简体中文](README.zh-CN.md) · Version 0.5.0 · Java projects · IntelliJ IDEA 2026.3 · [MIT License](LICENSE)

**Where does this request write to the database?** Start at a Java method and follow calls through interfaces to the repository. Select a method to see the path that led there, then jump to the line that calls it.

CallFlow uses IntelliJ's Java PSI and project indexes locally. It requires no external index, service or API key. The plugin controls are in Chinese. The guide below includes their English meanings.

![CallFlow shows two possible payment implementations and the selected path from checkout through submit to save](docs/checkout.png)

*The plugin's tree and path panes, rendered in a headless IDEA instance with the [checkout example](examples/demo/CheckoutController.java).*

## Try the checkout example

1. Copy [CheckoutController.java](examples/demo/CheckoutController.java) into the `demo` package under a Java source root. Wait for indexing. No database or payment service is needed.
2. Place the caret inside `checkout(int)`. Use **Find Action** and search for **CallFlow**, or right-click and select **查看业务调用链 (CallFlow)**.
3. Follow `OrderService.submit`. The example has one implementation, so the tree shows `OrderServiceImpl.submit` directly. Expand **1.3** to see both candidates for `Payment.charge`.
4. Select **1.4**. The right pane shows `checkout → submit → save`. Press **Enter** to open the declaration of `save`. Use **定位调用处** to jump to the line in `submit` that calls it.

The early return in `submit` is intentional. If inventory is unavailable, execution stops before payment or persistence. The tree shows the calls the source permits. It cannot tell which branch ran for a particular request.

## Explore a project

| Question | Control |
| --- | --- |
| What does this method call? | **↓ 下游调用** expands callees on demand. |
| Who calls it? | **↑ 上游调用** includes possible callers through parent interfaces. |
| How do I compare two paths? | **以此为起点** opens the selection in another tab. Returning to an existing root restores its tab, filters and selection. |
| What changed after an edit? | **刷新** rebuilds the current tree. |

Start with **精简** (compact) to hide common getters, builders, logging, conversions and library calls. **标准** (standard) restores conversions and parameter types. **全部** (all) shows all resolved calls, with external library methods as leaves. These filters apply downstream only.

Layer labels such as *Service* and *Repository* come from class names. For a missing call, switch to **全部**, check the unresolved count and verify project dependencies and indexing. Reflection, runtime proxy dispatch and calls across services are outside the analysis.

## Build and install

Tested on macOS with JDK 21 on the command line and IntelliJ IDEA 2026.3.2 (build 263). The scripts use the IDE's bundled Kotlin compiler and JetBrains Runtime. The plugin targets the 263.* build line.

```bash
# Set IDEA_HOME only if your installation differs from this default.
export IDEA_HOME="/Applications/IntelliJ IDEA.app/Contents"
./build.sh
```

In **Settings → Plugins → Gear → Install Plugin from Disk**, select `dist/callflow-idea-0.5.0.zip`. Restart the IDE if prompted. The Java plugin must be enabled.

## Verify

```bash
./build.sh test
```

The test runner opens an isolated, headless IDEA project with two Java fixtures. It checks interface resolution, reverse lookup, recursion, filtering, the checkout paths, tab state and theme changes. A successful run ends with `CALLFLOW PASS`. Generated IDE data stays under `build/` and is excluded from the plugin archive.

## Source map

- [CallGraph.kt](src/main/kotlin/callflow/CallGraph.kt) resolves method references, implementations and call sites.
- [CallFlowPanel.kt](src/main/kotlin/callflow/CallFlowPanel.kt) handles tabs, background analysis and source navigation.
- [FlowView.kt](src/main/kotlin/callflow/FlowView.kt) renders the tree and selected path.
