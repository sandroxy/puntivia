# Repository conventions

- Keep native Android and iOS implementations, public contracts and SDK build inputs here. The integration repository owns runnable hosts and device acceptance.
- Decompose by responsibility and lifecycle. Use names that describe behavior. Keep provider-specific implementation details inside native modules.
- Preserve host-owned permissions, privacy decisions, coordinate settings, errors and diagnostic timing across adapters. Introduce a public capability only when its implementation and verification exist.
- Maintain the Simplified Chinese and English root guides together. Write clear English API comments about invariants, lifecycle and non-obvious constraints. Keep investigation notes and private evidence in ignored local directories.
- Keep machine paths, AKs, signing credentials, vendor binaries and generated consumers out of Git. Verify the affected native modules and consumer paths before a milestone commit. Report simulator, build and device evidence separately.
- For Inspector UI changes, follow [Inspector visual parity](DEVELOPMENT.md#inspector-visual-parity). Check the actual controls in matching Android and iOS states, including changes in data, emphasis and interaction. Document any intentional platform differences and unverified states.
- Never inject simulated device locations into physical Android or iOS devices. Run location injection and deterministic movement tests only on emulators or simulators; physical-device acceptance must use natural locations and movement.
- Use a concise Chinese commit subject, a blank line and three to five focused bullets. Publishing and pushing require the owner's explicit instruction.
- Make local commits at independently verified milestones. Keep each change complete and reviewable, including its affected contract and consumer checks.
- Write public guides for a developer who has not read the development conversation. Keep one authoritative description of each behavior. Use durable names, explicit units and real native errors; distinguish missing data from measured zero.
