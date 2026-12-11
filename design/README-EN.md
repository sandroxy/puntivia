# Puntivia visual design system

**Optical Atlas · 1.0.0**

A spatial instrument with the editorial character of an atlas. The system combines deliberate composition, precise relationships between readings, jade glass and warm champagne light.

The visual direction has been accepted. The extended components, light appearance and page patterns in this edition are proposals for visual review, not evidence of a completed native migration. Chinese chapters are the authoritative design guidance; stable English identifiers connect tokens, patterns and native implementations.

Start with [the guide](README.md), [platform mapping](implementation/platforms.md) and [acceptance criteria](implementation/validation.md). Source values live in [the token file](tokens/optical-atlas.tokens.json); [coverage](patterns/coverage.json) maps both native page enums and map contexts to design patterns.

```sh
python3 -m venv .build/design-handbook-tools
.build/design-handbook-tools/bin/python -m pip install -r design/handbook/requirements.txt
.build/design-handbook-tools/bin/python design/handbook/build.py --check
.build/design-handbook-tools/bin/python design/handbook/build.py --pdf
```

Python 3.10+ is required. PDF export uses an existing Chrome/Chromium installation; HTML generation does not need a browser. Open `.build/design-handbook/index.html` directly for the offline handbook. Generated HTML, PDF and ZIP packages stay outside Git. Review references and required assets are versioned inputs.

SDK basemaps, official route/transit colors, geometry and attribution are external constraints. This system governs application-owned overlays and interface elements. Existing functionality, coordinate semantics, privacy ownership and task lifecycles remain authoritative. Native visual validation is a separate milestone.
