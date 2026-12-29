# Puntivia Optical Atlas

[简体中文](README.md) · [System and native revision](system.json) · [Page sources](pages/README.md) · [Licenses](assets/README.md)

[Open the offline handbook](build/index.html) after building it locally. The page atlas and component guide share one entry point. Search by page name or stable identifier and choose a platform, state, appearance, accent, width and text scale.

## Reading the atlas

- Compare [map selections](build/index.html#page/map-selected), [vertex insertion](build/index.html#page/map-draw?state=insert), [route planning](build/index.html#page/routes), [location records](build/index.html#page/history-record) and [settings](build/index.html#page/settings).
- Open the [reference guide](build/index.html#cover) for colors, typography, component examples, workflows and verification. Examples use the same renderers as the pages.
- Native code defines behavior. The handbook uses Chinese sample copy, a schematic offline map and browser approximations of optical effects. It expands long pages and shows the dock at the end. It never calls location, map or download services.

Open [Background location](build/index.html#page/background), expand the [first background interval](build/index.html#page/background-detail?state=period-2) and inspect [its updates](build/index.html#page/background-reports?state=period-2). The [continuity guide](build/index.html#background) covers time windows, missing evidence and [switching between active tasks](build/index.html#page/current-tasks).

Switch from [following a live recording](build/index.html#page/recording?state=live) to the [full path](build/index.html#page/recording?state=overview). Compare the [summary](build/index.html#page/recording?state=saved) with the [track library](build/index.html#page/recording-library). The [recording chapter](build/index.html#recordings) explains active time, the full span, playback time and the difference between pauses and request interruptions.

Open [track replay](build/index.html#page/track-replay), [point spacing](build/index.html#page/track-analysis) or [line tolerance](build/index.html#page/track-process?state=tune) to compare observations, reports and drawing vertices from the same illustrative dataset. These offline previews show representative states and never change device location.

## Build

Run from the repository root with Python 3.10 or newer, Node.js and npm. Prepare the shared tools once and refresh them when pinned dependencies change.

```sh
python3 -m venv .build/design-handbook-tools
.build/design-handbook-tools/bin/python -m pip install -r design/handbook/requirements.txt
python3 design/handbook/dependencies.py
```

Validate the sources and generate the current edition.

```sh
.build/design-handbook-tools/bin/python design/handbook/build.py --check
.build/design-handbook-tools/bin/python design/handbook/build.py
```

Open `design/build/index.html`. Keep the adjacent `assets` directory when moving the offline output. The build directory is ignored. Maintain the Markdown, JSON, renderers and required licenses in Git. Keep only the current generated edition and avoid archived screenshots, videos and PDFs.

## Updating a reference

1. Compare the native revision recorded in `system.json` with the implementation. Review affected pages, states, shared components and localized copy using the [maintenance rules](implementation/validation.md).
2. Update the [coverage index](patterns/coverage.json), page data and [tokens](tokens/optical-atlas.tokens.json). Record the actual native commit that was reviewed.
3. When tracked native inputs change, run `.build/design-handbook-tools/bin/python design/handbook/build.py --accept-source-review` only after reviewing the changes. Validate and rebuild.
4. Inspect the browser output. Record simulator and device results separately. Retire obsolete entries, examples and unused assets together. Git retains earlier editions.
