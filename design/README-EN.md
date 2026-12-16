# Puntivia visual design system

**Optical Atlas**

An editorial atlas built around precision instruments, directional light and liquid-glass controls. Tools Home sets the visual direction. The light and dark appearances, accents and full set of page compositions are ready for review. Both native inspectors apply the visual system to the four tabs, embedded workflows and their child views. Page labels distinguish custom compositions, shared panels and contextual states. Physical-device checks remain open.

Open `.build/design-handbook/index.html` for the current offline handbook and page atlas. Chinese Markdown defines design intent, JSON defines values and page content, and shared HTML components render the examples. See [the guide](README.md), [tokens](tokens/optical-atlas.tokens.json), [coverage](patterns/coverage.json) and [validation](implementation/validation.md).

Start at Tools Home, then compare pending and saved settings, provider distance and measured route geometry, request playback with and without continuous samples, history with and without a position, map selection, offline downloads and consent withdrawal. Keep one task in view while switching appearance and platform.

The atlas contains **144 page and substate concepts with 347 state views**, mapped to all 49 Android and 44 iOS page identifiers plus map contexts, sheets and confirmations. Switch platform, state, width, text scale, appearance and accent. Read the rationale, preserved relationships and permitted adaptations beside each page. [Page maintenance](pages/README.md) covers sources, fingerprints and retirement. The concepts use example data. Product behavior and device verification remain separate.

The **Color composition** chapter (`#accents`) compares warm gold, mist blue and silver across a single shared palette. Accent changes affect primary actions, selection and focus. Coordinates, switch states, map colors and lighting keep their own roles. The preview defaults to warm gold. Native inspectors read legacy clay, lake and pine as warm gold, mist blue and moon silver. Embedded panels can inherit the host accent.

The same HTML includes a **Glass study** (`#glass`): paired dark/light bottom bars, live refraction, a press-and-drag selection lens, three controlled backgrounds, and an opaque comparison. It adapts a pinned Fluvetro optical recipe for browser review; the page atlas now applies the same recipe to navigation docks, floating map controls, collapsed search, and key task selectors. Reading surfaces, forms, lists and long sheets stay opaque. On Android, the optional Fluvetro build samples Inspector pages and eligible map textures behind the dock. The default build and unavailable sources use an opaque backing. The iOS dock selects system glass, system material or an opaque backing according to OS version and transparency settings. See the [placement inventory](components/glass-placement.md) for adopted roles and boundaries, and [the optical recipe](tokens/glass-optics.json) for source provenance. Rendering failures are explicit, motion respects system preferences, and temporary graphics resources are released when leaving the study.

```sh
python3 -m venv .build/design-handbook-tools
.build/design-handbook-tools/bin/python -m pip install -r design/handbook/requirements.txt
python3 design/handbook/dependencies.py
.build/design-handbook-tools/bin/python design/handbook/build.py --check
.build/design-handbook-tools/bin/python design/handbook/build.py
```

Python 3.10+ and Node.js 24+ with npm are required. Pinned browser dependencies are installed under `.build/design-handbook-webdeps/`. html2canvas-pro samples only the current handbook DOM in memory; it does not save screenshots. The sampler and optical code are bundled into the offline HTML. Keep one current HTML build and its required assets. PDF, screenshot atlases, ZIP archives and versioned output copies are not maintained. Screenshots explicitly presented for review remain available until the user has viewed them and provided feedback; retire that batch when processing the next review, together with its obsolete comparison output. Disposable test captures are removed promptly. See [review-image retention](implementation/validation.md). Retire replaced outputs and unused assets; keep source history in Git. Generated output stays in `.build/`.

Accepted design changes must update the relevant source. Content and platform adaptation follow documented conditions. SDK basemaps, official route/transit colors, geometry and attribution remain external constraints. Existing functionality, privacy ownership and task lifecycles remain authoritative.
