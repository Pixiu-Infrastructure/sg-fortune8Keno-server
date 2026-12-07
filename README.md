# sg-fortune8Keno-server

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
