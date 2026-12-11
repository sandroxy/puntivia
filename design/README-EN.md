# Puntivia visual design system

**Optical Atlas**

An editorial atlas with precise instruments, jade glass and warm champagne light. The direction is accepted; extended components and page designs remain proposals for visual review. Native UI migration is a separate milestone.

Open `.build/design-handbook/index.html` for the current offline handbook and page atlas. Chinese Markdown defines design intent, JSON defines values and page content, and shared HTML components render the examples. See [the guide](README.md), [tokens](tokens/optical-atlas.tokens.json), [coverage](patterns/coverage.json) and [validation](implementation/validation.md).

The current atlas contains **144 page and substate concepts with 333 state views**, mapped to all 49 Android and 44 iOS page identifiers plus map contexts, sheets and confirmations. Switch platform, state, width, text scale, appearance and accent; read the rationale, preserved relationships and permitted adaptation beside each page. [Page maintenance](pages/README.md) describes authored sources, functional-source fingerprints and retirement. These are complete visual references with example data, not a working product or device acceptance evidence.

The same HTML includes a **Glass study** (`#glass`): paired dark/light bottom bars, live refraction, a press-and-drag selection lens, three controlled backgrounds, and an opaque comparison. It adapts a pinned Fluvetro optical recipe for browser review; existing page concepts and native code do not adopt it yet. See the [placement inventory](components/glass-placement.md) for candidates and boundaries, and [the optical recipe](tokens/glass-optics.json) for source provenance. Rendering failures are explicit, motion respects system preferences, and temporary graphics resources are released when leaving the study.

```sh
python3 -m venv .build/design-handbook-tools
.build/design-handbook-tools/bin/python -m pip install -r design/handbook/requirements.txt
.build/design-handbook-tools/bin/python design/handbook/build.py --check
.build/design-handbook-tools/bin/python design/handbook/build.py
```

Python 3.10+ is required. Keep one current HTML build and its required assets. PDF, screenshots, ZIP archives and versioned output copies are not maintained. Retire replaced outputs and unused assets; keep source history in Git. Generated output stays in `.build/`.

Accepted design changes must update the relevant source. Content and platform adaptation follow documented conditions. SDK basemaps, official route/transit colors, geometry and attribution remain external constraints. Existing functionality, privacy ownership and task lifecycles remain authoritative.
