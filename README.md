# sg-fortune8Keno-server

## Versioning and releases

The engine version is `ENGINE_VERSION` in `GameController` and the version in `pom.xml`. Every
pull request adds one line with its number under `Version: development (unreleased)` in
`CHANGELOG.md`. For a release: bump the version, rename that heading to
`Version: X.Y.Z (YYYY-MM-DD)`, merge, then tag `main` with `vX.Y.Z`. Any change to the maths or
the round result is a new version.

## Release build

The image built from a commit is the same every time: the base images are pinned by digest
(`tools/pin-base-images.sh` moves them to newer patch releases), the jar has a fixed build
timestamp (`project.build.outputTimestamp` in `pom.xml`), and `mvn verify` runs inside the
Docker build, so the jar in the image is the one that passed the tests. CI, the Docker build and
`tools/vt.sh` all use Java 17.

`GET /keno-pixiugame/fortune8Keno/version` shows which build is running:

```json
{"engineVersion": "1.0.0",
 "build": {"version": "1.0.0", "commit": "<git sha>", "jarSha256": "<sha-256 of app.jar>"},
 "rigging": {"built": false, "enabled": false}}
```

Health: `GET /keno-pixiugame/fortune8Keno/health` (liveness, also the Docker `HEALTHCHECK`) and
`GET /keno-pixiugame/fortune8Keno/health/rng` (this host reaches the platform RNG and it returns
`[0, n)` as the engine expects; `503` otherwise). The container runs as an unprivileged user.

`build.version` is the image version from CI (tag `v1.2.3` gives `1.2.3`, a branch build gives
`1.0.<run>`); a local build without CI shows `"version": "local"`. A release is a git tag
`vX.Y.Z` on `main`; that image is built with `RIGGING=disabled`.

## Volume test (VT)

`tools/vt.sh` plays the production engine (start -> collect, through `GamePlayService`,
`SpinGame` and `RngClient`) with a seeded RNG answering in place of SG's `/irgs/rng`, and
compares every paytable and pick level with the exact theory.

```bash
bash tools/vt.sh --rtp 92 --picks 10 --rounds 10000000   # quick check
bash tools/vt.sh --rounds 1000000000                     # 86/89/92 x picks 2-10
```

Per pick level the report gives the RTP with its z-score and 99% interval, the win standard
deviation, the hit rate, the Fortune 8 Ball rate and its share of the RTP, the winnings cap
rate, the max win and the outcome that paid it, the hit and win distributions, the totals
(staked, paid, winning rounds, 8 Ball triggers, awards >= 10/20/50/100/1000 x stake), the RTP
convergence over the run, the difference from theory and whether it is within 0.1 pp, the RTP
of each paytable over all pick levels, chi-square tests of the draw (every ball, and every
ball as the 20th ball), and independent checks of every round (hits, 20th ball, x8, cap,
cents, start pays 0, collect pays `pendingCashWin`). Same seed, rounds and chunk give
the same result on any machine. Output: `target/vt/f8k-vt-<date>.{txt,csv,json}`.
