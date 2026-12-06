# Releasing

How agent44 for Android is developed and released. It's published to JitPack (`com.github.agent44-ai:agent44-android`). The product website is [agent44.ai](https://agent44.ai).

Merge pull requests to `main`. When users will notice a change, add a line under `## Unreleased` in `CHANGELOG.md`. To ship, open a pull request that bumps the version and moves `## Unreleased` to the new version, merge it, and push a `vX.Y.Z` tag.

## Branches

- **`main` is the only long-lived branch.** It's protected: every change arrives through a pull request with passing CI, and force-pushes and deletion are blocked.
- Work happens on short-lived branches, merged with **squash merge only**. The PR title becomes the commit, so it follows [Conventional Commits](CONTRIBUTING.md#pull-request-titles). Head branches are deleted on merge.
- **`release/X.Y`** is created only when an older minor version needs a fix after `main` has moved on (see Hotfixes). There are no develop or long-running release branches.

## Cutting a release

1. Open a PR that bumps the version in `sdkVersion` in `agent44/build.gradle.kts` (each SDK has its own version number: it doesn't have to match the other SDKs'), and moves `## Unreleased` in `CHANGELOG.md` to `## X.Y.Z`.
2. Merge it.
3. Tag the merge commit on `main` and push the tag:

   ```sh
   git switch main && git pull
   git tag -a vX.Y.Z -m "vX.Y.Z"
   git push origin vX.Y.Z
   ```

4. The **Release** workflow (`.github/workflows/release.yml`) checks that the tag matches the version in the code, runs the tests, publishes and creates the GitHub release from the changelog's `## X.Y.Z` section.

JitPack builds the library from a Git tag, and its version is the tag's name, so apps depend on `com.github.agent44-ai:agent44-android:vX.Y.Z`. Tags are only ever `vX.Y.Z`. The workflow creates the GitHub release and asks JitPack to build it. No credentials are needed.

A tag with a suffix (`v0.8.0-beta.1`) makes a prerelease. If the workflow fails before publishing, fix it on `main`, delete the tag (`git push origin :refs/tags/vX.Y.Z`) and tag again. Once a version is published, never reuse its number: release the next patch. Pushing the same tag again is safe: if that version is already published, the workflow says so and still creates the GitHub release.

## Hotfixes for an older version

Only when users on an older minor version need a fix that can't wait for them to upgrade:

1. `git switch -c release/X.Y vX.Y.Z` (from the last tag of that minor) and push the branch.
2. Open a PR against `release/X.Y` with the fix (usually a cherry-pick from `main`) and the patch version bump.
3. Merge, tag `vX.Y.(Z+1)` on `release/X.Y`, push the tag.

The fix must land on `main` too, if it applies there.
