# Puntivia visual design system

**Optical Atlas**

An editorial atlas with precise instruments, opaque jade reading surfaces and liquid-glass controls. The direction, light/dark palettes and material system are accepted; accent palettes and page compositions remain subject to visual review. Native UI migration is a separate milestone.

Open `.build/design-handbook/index.html` for the current offline handbook and page atlas. Chinese Markdown defines design intent, JSON defines values and page content, and shared HTML components render the examples. See [the guide](README.md), [tokens](tokens/optical-atlas.tokens.json), [coverage](patterns/coverage.json) and [validation](implementation/validation.md).

An [independent dark Tools Home composition](studies/README.md) is under review at `.build/design-study/index.html`. It has not replaced the handbook page. Palette and composition changes must be evaluated as complete pages before adoption across the system.

The current atlas contains **144 page and substate concepts with 333 state views**, mapped to all 49 Android and 44 iOS page identifiers plus map contexts, sheets and confirmations. Switch platform, state, width, text scale, appearance and accent; read the rationale, preserved relationships and permitted adaptation beside each page. [Page maintenance](pages/README.md) describes authored sources, functional-source fingerprints and retirement. These are complete visual references with example data, not a working product or device acceptance evidence.

The **Color composition** chapter (`#accents`) links to complete dark/light Tools and Location Configuration pages using one coordinated palette. Secondary controls and glass labels use neutral reading colors; emphasis is concentrated on the primary action. Jade materials and the optical recipe are unchanged. This scheme is under review on those two pages only; alternative accents and native preference migration remain undecided.

The same HTML includes a **Glass study** (`#glass`): paired dark/light bottom bars, live refraction, a press-and-drag selection lens, three controlled backgrounds, and an opaque comparison. It adapts a pinned Fluvetro optical recipe for browser review; the page atlas now applies the same recipe to navigation docks, floating map controls, collapsed search, and key task selectors. Reading surfaces, forms, lists and long sheets stay opaque. Native code has not been migrated. See the [placement inventory](components/glass-placement.md) for adopted roles and boundaries, and [the optical recipe](tokens/glass-optics.json) for source provenance. Rendering failures are explicit, motion respects system preferences, and temporary graphics resources are released when leaving the study.

```sh
python3 -m venv .build/design-handbook-tools
.build/design-handbook-tools/bin/python -m pip install -r design/handbook/requirements.txt
python3 design/handbook/dependencies.py
.build/design-handbook-tools/bin/python design/handbook/build.py --check
.build/design-handbook-tools/bin/python design/handbook/build.py
```

Python 3.10+ and Node.js 24+ with npm are required. Pinned browser dependencies are installed under `.build/design-handbook-webdeps/`. html2canvas-pro samples only the current handbook DOM in memory; it does not save screenshots. The sampler and optical code are bundled into the offline HTML. Keep one current HTML build and its required assets. PDF, screenshot atlases, ZIP archives and versioned output copies are not maintained. Screenshots explicitly presented for review remain available until the user has viewed them and provided feedback; retire that batch when processing the next review, together with its obsolete comparison output. Disposable test captures are removed promptly. See [review-image retention](studies/README.md). Retire replaced outputs and unused assets; keep source history in Git. Generated output stays in `.build/`.

Accepted design changes must update the relevant source. Content and platform adaptation follow documented conditions. SDK basemaps, official route/transit colors, geometry and attribution remain external constraints. Existing functionality, privacy ownership and task lifecycles remain authoritative.
