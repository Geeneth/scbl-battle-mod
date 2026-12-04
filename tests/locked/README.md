# Locked tests

Tests that pin `docs/invariants.md`. `brain/` holds Python tests (plain asserts, `__main__` prints `ok`); `java/` holds JUnit tests in package `scbl.bridge`, compiled with the mod's tests.

Adding a file here is allowed. Modifying, renaming or deleting an existing file here (or `docs/invariants.md`) fails the "Locked files guard" check unless the PR has the `locked-change-approved` label, which only Geeneth adds.
