# Contributing to NOURMAN

1. Branch from `main`: `phase-N/topic`, `fix/topic` or `docs/topic`.
2. Keep commits small and explain why in the message.
3. Open a pull request. CI must pass before merge.

## Rules
- Contributions are licensed GPL-3.0-or-later. New source files start with `// SPDX-License-Identifier: GPL-3.0-or-later`.
- Dependencies must be GPL-compatible. No proprietary SDKs, Google Play Services, trackers or closed binaries.
- The merged manifest must not contain a network permission.
- User-visible text goes in string resources. Use start/end, never left/right.
- No stubs or fake data presented as finished work.
- Only commit audio you have the right to redistribute. Prefer generated fixtures.
