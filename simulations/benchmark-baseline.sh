#!/usr/bin/env bash
# Benchmark-Baseline: HARD vs HARD auf dem Kandidaten-Seed-Pool, danach
# neutraler Filter zum eingefrorenen Benchmark-Pool.
#
# Der Pool wird VOR jedem Herausforderer eingefroren und haengt nur von der
# Mirror-Baseline ab (bei identischen KIs ist der Sitz irrelevant, daher
# 1 Partie pro Seed). Filter (Default, per Env ueberschreibbar):
#   - nur entschiedene Partien (kein REMIS/LIMIT/FEHLER)
#   - Partie-Laenge AI_BENCH_MIN_STEPS..AI_BENCH_MAX_STEPS (Default 250..700)
#   - kein Blowout: Restkarten des Verlierers <= AI_BENCH_MAX_LOSER_REST (Default 35)
#
# Ergebnis: simulations/benchmark-pool.txt (eingefrorener Pool) plus
# timestamped Archiv unter app/build/reports/ai-vs-ai-benchmark/.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SEED_FILE="${AI_BENCH_SEED_FILE:-$ROOT/simulations/benchmark-seeds.txt}"
POOL_FILE="${AI_BENCH_POOL_FILE:-$ROOT/simulations/benchmark-pool.txt}"
MIN_STEPS="${AI_BENCH_MIN_STEPS:-250}"
MAX_STEPS="${AI_BENCH_MAX_STEPS:-700}"
MAX_LOSER_REST="${AI_BENCH_MAX_LOSER_REST:-35}"
WINDOW="${AI_BENCH_WINDOW:-1000}"

ARCHIVE_ROOT="$ROOT/app/build/reports/ai-vs-ai-benchmark"
TIMESTAMP="$(date +%Y%m%d-%H%M%S)"
ARCHIVE="$ARCHIVE_ROOT/baseline-$TIMESTAMP"
RAW="$ARCHIVE/raw"
mkdir -p "$RAW"

CANDIDATES="$(grep -cvE '^\s*(#|$)' "$SEED_FILE")"
echo "Benchmark-Baseline: HARD vs HARD auf $CANDIDATES Kandidaten-Seeds (Fenster=$WINDOW)"
echo "Filter: entschieden, Schritte $MIN_STEPS..$MAX_STEPS, Verlierer-Rest <= $MAX_LOSER_REST"
echo "Archiv: $ARCHIVE"

LOG="$ARCHIVE/gradle.log"
set +e
(
    cd "$ROOT" || exit 1
    AI_SIM_SEED_FILE="$(cygpath -w "$SEED_FILE")" \
    AI_SIM_P0=HARD AI_SIM_P1=HARD \
    AI_SIM_ALLOW_LONG=true \
    AI_SIM_MAX_ACTIONS="$WINDOW" AI_SIM_MAX_TURN_ACTIONS="$WINDOW" \
    AI_SIM_REPORT_DIR="$(cygpath -w "$RAW")" \
    ./gradlew --quiet --no-build-cache cleanTestDebugUnitTest testDebugUnitTest \
        --tests "com.example.streitpatience.AiVsAiSimulationTest"
) >"$LOG" 2>&1
STATUS=$?
set -e

if [[ ! -f "$RAW/results.txt" ]]; then
    echo "Simulation ohne Ergebnisse (Gradle-Status $STATUS). Letzte Log-Zeilen:"
    tail -n 40 "$LOG"
    exit 1
fi
cat "$RAW/summary.txt"

# Neutraler Filter -> eingefrorener Pool
TMP_SEEDS="$ARCHIVE/pool-seeds.txt"
: > "$TMP_SEEDS"
awk -v min="$MIN_STEPS" -v max="$MAX_STEPS" -v maxrest="$MAX_LOSER_REST" -v out="$TMP_SEEDS" '
{
    seed=""; ergebnis=""; schritte=0; rest=""
    for (i = 1; i <= NF; i++) {
        if ($i ~ /^seed=/) seed = substr($i, 6)
        else if ($i ~ /^ergebnis=/) ergebnis = substr($i, 10)
        else if ($i ~ /^schritte=/) schritte = substr($i, 10) + 0
        else if ($i ~ /^rest=/) rest = substr($i, 6)
    }
    split(rest, rr, "/")
    if (ergebnis == "SIEG_0") loser = rr[2] + 0
    else if (ergebnis == "SIEG_1") loser = rr[1] + 0
    else { rej_result++; next }
    if (schritte < min || schritte > max) { rej_steps++; next }
    if (loser > maxrest) { rej_rest++; next }
    print seed > out
    keep++
}
END {
    printf "behalten=%d verworfen_ergebnis=%d verworfen_schritte=%d verworfen_blowout=%d\n", \
        keep, rej_result, rej_steps, rej_rest
}' "$RAW/results.txt" | tee "$ARCHIVE/filter-report.txt"

{
    echo "# Benchmark-Pool, eingefroren $(date +%Y-%m-%d)"
    echo "# Quelle: HARD-vs-HARD-Baseline, Archiv: $ARCHIVE"
    echo "# Filter: entschiedene Partien, Schritte $MIN_STEPS..$MAX_STEPS, Verlierer-Rest <= $MAX_LOSER_REST"
    echo "# Herausforderer wird auf genau diesen Seeds in beiden Sitzen gemessen."
    cat "$TMP_SEEDS"
} > "$POOL_FILE"

POOL_SIZE="$(grep -cvE '^\s*(#|$)' "$POOL_FILE")"
echo "Eingefrorener Pool: $POOL_FILE ($POOL_SIZE Seeds)"
if [[ "$STATUS" -ne 0 ]]; then
    echo "Gradle-Status $STATUS; volle Ausgabe: $LOG"
    exit "$STATUS"
fi
